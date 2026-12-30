#include "tpms_link.h"
#include "tpms_link_text.h"
#include "tpms_decoder_hook.h"

#include <Arduino.h>
#include <NimBLEDevice.h>
#include <freertos/FreeRTOS.h>
#include <freertos/queue.h>
#include <stdio.h>
#include <string.h>

#ifndef TPMS_LINK_DEVICE_NAME
#define TPMS_LINK_DEVICE_NAME "TPMS-SDR-ESP32"
#endif

// Nordic UART Service, see docs/ESP32_PROTOCOL.md.
static const char* kNusServiceUuid = "6E400001-B5A3-F393-E0A9-E50E24DCCA9E";
static const char* kNusRxUuid = "6E400002-B5A3-F393-E0A9-E50E24DCCA9E";
static const char* kNusTxUuid = "6E400003-B5A3-F393-E0A9-E50E24DCCA9E";

// Default ATT MTU is 23 bytes: 20 bytes of payload fit in every notification.
static const size_t kBleChunkSize = 20;
static const uint16_t kNoConnHandle = 0xFFFF;

static const UBaseType_t kQueueDepth = 12;
static const uint32_t kStatusIntervalMs = 2000;

struct QueuedReading {
    SensorReading reading;
    uint32_t epoch;
};

static QueueHandle_t s_queue = nullptr;
static NimBLECharacteristic* s_txCharacteristic = nullptr;

static portMUX_TYPE s_stateMux = portMUX_INITIALIZER_UNLOCKED;
static bool s_scanning = false;
static uint32_t s_epoch = 0;
static uint16_t s_txConnHandle = kNoConnHandle;

static portMUX_TYPE s_statsMux = portMUX_INITIALIZER_UNLOCKED;
static uint32_t s_queueDrops = 0;
static uint32_t s_bleNotifyFailures = 0;

static void copyText(char* dest, size_t destSize, const char* source) {
    if (dest == nullptr || destSize == 0) {
        return;
    }
    if (source == nullptr) {
        dest[0] = '\0';
        return;
    }
    strncpy(dest, source, destSize - 1);
    dest[destSize - 1] = '\0';
}

void SensorReading::setId(const char* value) {
    size_t n = 0;
    if (value != nullptr) {
        for (const char* p = value; *p != '\0'; p++) {
            char c = *p;
            if (c == ':' || c == '-' || c == ' ') {
                continue;
            }
            if (c >= 'a' && c <= 'f') {
                c = (char)(c - 'a' + 'A');
            }
            bool isHex = (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F');
            if (!isHex || n >= 16) {
                n = 0;
                break;
            }
            id[n++] = c;
        }
    }
    if (n < 4) {
        n = 0;
    }
    id[n] = '\0';
}

void SensorReading::setRssi(int value) {
    rssi = (int16_t)value;
    hasRssi = true;
}

void SensorReading::setFreqMhz(float value) {
    freqMhz = value;
    hasFreqMhz = true;
}

void SensorReading::setProtocol(const char* value) {
    copyText(protocol, sizeof(protocol), value);
    hasProtocol = true;
}

void SensorReading::setWheel(const char* value) {
    copyText(wheel, sizeof(wheel), value);
    hasWheel = true;
}

void SensorReading::setPressureKpa(float value) {
    pressureKpa = value;
    hasPressureKpa = true;
}

void SensorReading::setTempC(float value) {
    tempC = value;
    hasTempC = true;
}

void SensorReading::setBatteryOk(bool value) {
    batteryOk = value;
    hasBatteryOk = true;
}

static CommandFramer s_usbFramer;
static CommandFramer s_bleFramer;

static void onCommandLine(const char* line);

static void setScanning(bool enabled) {
    portENTER_CRITICAL(&s_stateMux);
    if (s_scanning != enabled) {
        s_scanning = enabled;
        // Readings queued before this change carry the old epoch and are dropped.
        s_epoch++;
    }
    portEXIT_CRITICAL(&s_stateMux);
}

bool tpmsLinkIsScanning() {
    portENTER_CRITICAL(&s_stateMux);
    bool scanning = s_scanning;
    portEXIT_CRITICAL(&s_stateMux);
    return scanning;
}

static void setTxConnHandle(uint16_t connHandle) {
    portENTER_CRITICAL(&s_stateMux);
    s_txConnHandle = connHandle;
    portEXIT_CRITICAL(&s_stateMux);
}

static uint16_t txConnHandle() {
    portENTER_CRITICAL(&s_stateMux);
    uint16_t connHandle = s_txConnHandle;
    portEXIT_CRITICAL(&s_stateMux);
    return connHandle;
}

static void onCommandLine(const char* line) {
    CommandAction action = parseCommandLine(line);
    if (action == kCommandStart) {
        setScanning(true);
    } else if (action == kCommandStop) {
        setScanning(false);
    }
}

class RxCallbacks : public NimBLECharacteristicCallbacks {
public:
    void onWrite(NimBLECharacteristic* characteristic) override {
        NimBLEAttValue value = characteristic->getValue();
        s_bleFramer.feed(value.data(), value.length(), &onCommandLine);
    }
};

static RxCallbacks s_rxCallbacks;

// Keeps the connection that has notifications enabled on the TX characteristic.
class TxCallbacks : public NimBLECharacteristicCallbacks {
public:
    void onSubscribe(NimBLECharacteristic*, ble_gap_conn_desc* desc,
                     uint16_t subValue) override {
        if (desc == nullptr) {
            return;
        }
        // Bit 0 is set while the client has notifications enabled.
        if ((subValue & 0x0001) != 0) {
            setTxConnHandle(desc->conn_handle);
        } else if (txConnHandle() == desc->conn_handle) {
            setTxConnHandle(kNoConnHandle);
        }
    }
};

static TxCallbacks s_txCallbacks;

class ServerCallbacks : public NimBLEServerCallbacks {
public:
    void onDisconnect(NimBLEServer*) override {
        // Stop scanning when the BLE client disconnects. The next client sends "start".
        setTxConnHandle(kNoConnHandle);
        setScanning(false);
    }
};

static ServerCallbacks s_serverCallbacks;

static void sendLineUsb(const char* line) {
#if defined(ARDUINO_USB_CDC_ON_BOOT) && ARDUINO_USB_CDC_ON_BOOT
    if (!Serial) {
        return;
    }
#endif
    Serial.print(line);
}

// Sends one notification and reports whether the BLE stack accepted it.
// Takes ownership of the packet on success and on failure.
static const uint8_t kLineFeedByte = '\n';

static bool notifyChunk(uint16_t connHandle, const uint8_t* data, size_t length) {
    os_mbuf* packet = ble_hs_mbuf_from_flat(data, (uint16_t)length);
    if (packet == nullptr) {
        return false;
    }
    return ble_gatts_notify_custom(connHandle, s_txCharacteristic->getHandle(), packet) == 0;
}

// True after a failed send left a partial line open on the BLE link.
// Only sendLineBle() uses this flag.
static bool s_bleLineOpen = false;

static void recordBleNotifyFailure() {
    portENTER_CRITICAL(&s_statsMux);
    s_bleNotifyFailures++;
    portEXIT_CRITICAL(&s_statsMux);
}

static void sendLineBle(const char* line) {
    if (s_txCharacteristic == nullptr) {
        return;
    }
    uint16_t connHandle = txConnHandle();
    if (connHandle == kNoConnHandle) {
        return;
    }

    // Close a partial line from a failed send before sending a new line.
    // Hold the new line until the line feed goes out, so the app never joins
    // the new event to the broken one.
    if (s_bleLineOpen) {
        if (!notifyChunk(connHandle, &kLineFeedByte, 1)) {
            recordBleNotifyFailure();
            return;
        }
        s_bleLineOpen = false;
    }

    const uint8_t* data = (const uint8_t*)line;
    const size_t total = strlen(line);
    size_t offset = 0;
    while (offset < total) {
        size_t chunk = total - offset;
        if (chunk > kBleChunkSize) {
            chunk = kBleChunkSize;
        }
        if (!notifyChunk(connHandle, data + offset, chunk)) {
            recordBleNotifyFailure();
            // Some bytes of this line were sent. The next send closes the line.
            s_bleLineOpen = (offset > 0);
            return;
        }
        offset += chunk;
    }
}

bool tpmsLinkPublish(const SensorReading& reading) {
    if (s_queue == nullptr) {
        return false;
    }

    QueuedReading item;
    item.reading = reading;
    portENTER_CRITICAL(&s_stateMux);
    item.epoch = s_epoch;
    portEXIT_CRITICAL(&s_stateMux);

    bool queued = xQueueSend(s_queue, &item, 0) == pdTRUE;
    if (!queued) {
        portENTER_CRITICAL(&s_statsMux);
        s_queueDrops++;
        portEXIT_CRITICAL(&s_statsMux);
    }
    return queued;
}

static void sendStatus() {
    ReceiverStatus status;
    status.cc1101Ready = tpmsDecoderIsReady();
    tpmsDecoderGetDecodeCounts(&status.decodeRows, &status.decodeFrames);
    portENTER_CRITICAL(&s_statsMux);
    status.queueDrops = s_queueDrops;
    status.bleNotifyFailures = s_bleNotifyFailures;
    portEXIT_CRITICAL(&s_statsMux);

    char line[kSensorJsonMaxLength];
    if (!formatStatusJson(status, line, sizeof(line))) {
        return;
    }
    sendLineUsb(line);
    sendLineBle(line);
}

void tpmsLinkBegin() {
    Serial.begin(115200);

    s_queue = xQueueCreate(kQueueDepth, sizeof(QueuedReading));

    // NimBLE uses the init name for advertising and restarts advertising after
    // a disconnect by default.
    NimBLEDevice::init(TPMS_LINK_DEVICE_NAME);
    NimBLEServer* server = NimBLEDevice::createServer();
    // Static callback object: the server must not delete it.
    server->setCallbacks(&s_serverCallbacks, false);

    NimBLEService* service = server->createService(kNusServiceUuid);
    s_txCharacteristic = service->createCharacteristic(kNusTxUuid, NIMBLE_PROPERTY::NOTIFY);
    s_txCharacteristic->setCallbacks(&s_txCallbacks);
    NimBLECharacteristic* rxCharacteristic =
        service->createCharacteristic(kNusRxUuid, NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR);
    rxCharacteristic->setCallbacks(&s_rxCallbacks);
    service->start();

    NimBLEAdvertising* advertising = NimBLEDevice::getAdvertising();
    advertising->setScanResponse(true);
    advertising->addServiceUUID(kNusServiceUuid);
    advertising->start();
}

void tpmsLinkLoop() {
    // Commands from USB serial.
    while (Serial.available() > 0) {
        int value = Serial.read();
        if (value < 0) {
            break;
        }
        uint8_t byte = (uint8_t)value;
        s_usbFramer.feed(&byte, 1, &onCommandLine);
    }

    if (s_queue == nullptr) {
        return;
    }

    QueuedReading item;
    while (xQueueReceive(s_queue, &item, 0) == pdTRUE) {
        portENTER_CRITICAL(&s_stateMux);
        bool scanning = s_scanning;
        uint32_t epoch = s_epoch;
        portEXIT_CRITICAL(&s_stateMux);

        // Do not send events while stopped, or events queued before a state change.
        if (!scanning || item.epoch != epoch) {
            continue;
        }

        char line[kSensorJsonMaxLength];
        if (!formatSensorJson(item.reading, line, sizeof(line))) {
            continue;
        }
        sendLineUsb(line);
        sendLineBle(line);
    }

    static bool statusSent = false;
    static uint32_t lastStatusMs = 0;
    uint32_t nowMs = millis();
    if (!statusSent || (uint32_t)(nowMs - lastStatusMs) >= kStatusIntervalMs) {
        statusSent = true;
        lastStatusMs = nowMs;
        sendStatus();
    }
}
