#include "tpms_decoder_hook.h"

#include <Arduino.h>
#include <SPI.h>
#include <driver/gpio.h>
#include <esp_timer.h>

#include "tpms_frame_decode.h"
#include "tpms_manchester_slicer.h"

// CC1101 315 MHz receiver, connected over SPI with GDO0 as the data output.
#ifndef TPMS_RF_SCK
#define TPMS_RF_SCK 18
#endif
#ifndef TPMS_RF_MISO
#define TPMS_RF_MISO 19
#endif
#ifndef TPMS_RF_MOSI
#define TPMS_RF_MOSI 23
#endif
#ifndef TPMS_RF_CSN
#define TPMS_RF_CSN 5
#endif
#ifndef TPMS_RF_GDO0
#define TPMS_RF_GDO0 4
#endif
#ifndef TPMS_RF_FREQ_KHZ
#define TPMS_RF_FREQ_KHZ 315000
#endif
#ifndef TPMS_RF_XTAL_KHZ
#define TPMS_RF_XTAL_KHZ 26000
#endif
#ifndef TPMS_DEBUG_EDGES
#define TPMS_DEBUG_EDGES 0
#endif

namespace {

constexpr int kSckPin = TPMS_RF_SCK;
constexpr int kMisoPin = TPMS_RF_MISO;
constexpr int kMosiPin = TPMS_RF_MOSI;
constexpr int kCsnPin = TPMS_RF_CSN;
constexpr int kGdo0Pin = TPMS_RF_GDO0;

constexpr int kEdgeRingSize = 1024;  // Power of two.

// ------------------------- CC1101 driver -------------------------

struct RadioRegister {
    uint8_t address;
    uint8_t value;
};

// ASK/OOK, async serial data on GDO0, about 5 kbps, wide RX filter.
// FREQ2..FREQ0 are written from TPMS_RF_FREQ_KHZ in ccBegin().
const RadioRegister kRadioConfig[] = {
    {0x00, 0x0E},  // IOCFG2: GDO2 = carrier sense (not used)
    {0x02, 0x0D},  // IOCFG0: GDO0 = serial data output
    {0x03, 0x0F},  // FIFOTHR
    {0x06, 0x00},  // PKTLEN
    {0x07, 0x04},  // PKTCTRL1
    {0x08, 0x32},  // PKTCTRL0: async serial, no CRC, no whitening
    {0x09, 0x00},  // ADDR
    {0x0B, 0x06},  // FSCTRL1
    {0x0C, 0x00},  // FSCTRL0
    {0x10, 0x07},  // MDMCFG4: RX filter about 812 kHz, DRATE_E = 7
    {0x11, 0x93},  // MDMCFG3: about 5 kbps
    {0x12, 0x32},  // MDMCFG2: ASK/OOK, sync word not used in async mode
    {0x13, 0x02},  // MDMCFG1
    {0x14, 0xF8},  // MDMCFG0
    {0x15, 0x47},  // DEVIATN
    {0x16, 0x07},  // MCSM2
    {0x17, 0x3C},  // MCSM1: stay in RX
    {0x18, 0x18},  // MCSM0: calibrate on IDLE to RX
    {0x19, 0x16},  // FOCCFG
    {0x1A, 0x1C},  // BSCFG
    {0x1B, 0xC7},  // AGCCTRL2
    {0x1C, 0x00},  // AGCCTRL1
    {0x1D, 0xB2},  // AGCCTRL0
    {0x21, 0x56},  // FREND1
    {0x22, 0x11},  // FREND0: ASK/OOK
    {0x23, 0xE9},  // FSCAL3
    {0x24, 0x2A},  // FSCAL2
    {0x25, 0x00},  // FSCAL1
    {0x26, 0x1F},  // FSCAL0
    {0x29, 0x59},  // FSTEST
    {0x2A, 0x7F},  // PTEST
    {0x2B, 0x3F},  // AGCTEST
    {0x2C, 0x81},  // TEST2
    {0x2D, 0x35},  // TEST1
    {0x2E, 0x09},  // TEST0
};

void ccWrite(uint8_t address, uint8_t value) {
    SPI.beginTransaction(SPISettings(1000000, MSBFIRST, SPI_MODE0));
    digitalWrite(kCsnPin, LOW);
    SPI.transfer(address);
    SPI.transfer(value);
    digitalWrite(kCsnPin, HIGH);
    SPI.endTransaction();
}

uint8_t ccReadStatus(uint8_t address) {
    SPI.beginTransaction(SPISettings(1000000, MSBFIRST, SPI_MODE0));
    digitalWrite(kCsnPin, LOW);
    SPI.transfer((uint8_t)(address | 0xC0));
    uint8_t value = SPI.transfer(0x00);
    digitalWrite(kCsnPin, HIGH);
    SPI.endTransaction();
    return value;
}

void ccStrobe(uint8_t command) {
    SPI.beginTransaction(SPISettings(1000000, MSBFIRST, SPI_MODE0));
    digitalWrite(kCsnPin, LOW);
    SPI.transfer(command);
    digitalWrite(kCsnPin, HIGH);
    SPI.endTransaction();
}

void ccReset() {
    pinMode(kCsnPin, OUTPUT);
    digitalWrite(kCsnPin, HIGH);
    delayMicroseconds(5);
    digitalWrite(kCsnPin, LOW);
    delayMicroseconds(10);
    digitalWrite(kCsnPin, HIGH);
    delayMicroseconds(41);
    digitalWrite(kCsnPin, LOW);
    delayMicroseconds(10);
    uint32_t start = micros();
    while (digitalRead(kMisoPin) && (uint32_t)(micros() - start) < 2000) {
    }
    SPI.beginTransaction(SPISettings(1000000, MSBFIRST, SPI_MODE0));
    SPI.transfer(0x30);  // SRES
    start = micros();
    while (digitalRead(kMisoPin) && (uint32_t)(micros() - start) < 2000) {
    }
    digitalWrite(kCsnPin, HIGH);
    SPI.endTransaction();
    delay(2);
}

bool ccBegin() {
    ccReset();
    for (const RadioRegister& reg : kRadioConfig) {
        ccWrite(reg.address, reg.value);
    }

    // Frequency word = f_carrier * 2^16 / f_xtal.
    uint64_t divisor = (uint64_t)TPMS_RF_XTAL_KHZ * 1000ULL;
    uint64_t frequency = ((uint64_t)TPMS_RF_FREQ_KHZ * 1000ULL * 65536ULL + divisor / 2) / divisor;
    ccWrite(0x0D, (uint8_t)(frequency >> 16));  // FREQ2
    ccWrite(0x0E, (uint8_t)(frequency >> 8));   // FREQ1
    ccWrite(0x0F, (uint8_t)frequency);          // FREQ0

    ccStrobe(0x36);  // SIDLE
    delay(1);

    // CC1101 returns 0x14. Accept other non-zero IDs for compatible clones.
    uint8_t version = ccReadStatus(0x31);
    return version != 0x00 && version != 0xFF;
}

// ------------------------- GDO0 edge capture -------------------------

struct Edge {
    uint32_t timeUs;
    uint8_t level;
};

Edge s_edgeRing[kEdgeRingSize];
volatile uint16_t s_edgeHead = 0;
volatile uint16_t s_edgeTail = 0;
volatile uint32_t s_edgeDropCount = 0;
portMUX_TYPE s_edgeMux = portMUX_INITIALIZER_UNLOCKED;

void IRAM_ATTR onGdo0Edge() {
    uint32_t now = (uint32_t)esp_timer_get_time();
    uint8_t level = (uint8_t)gpio_get_level((gpio_num_t)kGdo0Pin);
    portENTER_CRITICAL_ISR(&s_edgeMux);
    uint16_t next = (uint16_t)((s_edgeHead + 1) & (kEdgeRingSize - 1));
    if (next != s_edgeTail) {
        s_edgeRing[s_edgeHead].timeUs = now;
        s_edgeRing[s_edgeHead].level = level;
        s_edgeHead = next;
    } else {
        s_edgeDropCount++;
    }
    portEXIT_CRITICAL_ISR(&s_edgeMux);
}

// ------------------------- Debug edge capture -------------------------

#if TPMS_DEBUG_EDGES
#ifndef TPMS_EDGE_CAPTURE_MAX
#define TPMS_EDGE_CAPTURE_MAX 4096
#endif

struct CapturedEdge {
    uint32_t timeUs;
    uint8_t level;
};

CapturedEdge s_debugEdges[TPMS_EDGE_CAPTURE_MAX];
int s_debugEdgeCount = 0;
bool s_debugOverflow = false;

void debugAddEdge(uint32_t timeUs, uint8_t level) {
    if (s_debugEdgeCount < TPMS_EDGE_CAPTURE_MAX) {
        s_debugEdges[s_debugEdgeCount].timeUs = timeUs;
        s_debugEdges[s_debugEdgeCount].level = level;
        s_debugEdgeCount++;
    } else {
        s_debugOverflow = true;
    }
}

void debugResetEdges() {
    s_debugEdgeCount = 0;
    s_debugOverflow = false;
}

uint32_t takeEdgeDropCount() {
    portENTER_CRITICAL(&s_edgeMux);
    uint32_t dropped = s_edgeDropCount;
    s_edgeDropCount = 0;
    portEXIT_CRITICAL(&s_edgeMux);
    return dropped;
}

// Prints one burst of saved GDO0 edges over USB serial.
void debugPrintEdges(uint32_t droppedEdges) {
    if (s_debugEdgeCount == 0) {
        s_debugOverflow = false;
        return;
    }
#if defined(ARDUINO_USB_CDC_ON_BOOT) && ARDUINO_USB_CDC_ON_BOOT
    // Do not wait for a USB CDC host that is not connected.
    if (!Serial) {
        debugResetEdges();
        return;
    }
#endif
    Serial.print("#EDGE_BEGIN count=");
    Serial.print(s_debugEdgeCount);
    Serial.print(" overflow=");
    Serial.print(s_debugOverflow ? 1 : 0);
    Serial.print(" dropped=");
    Serial.println(droppedEdges);
    for (int i = 0; i < s_debugEdgeCount; i++) {
        Serial.print("E ");
        Serial.print(s_debugEdges[i].timeUs);
        Serial.print(' ');
        Serial.println((int)s_debugEdges[i].level);
    }
    Serial.println("#EDGE_END");
    debugResetEdges();
}
#endif

// ------------------------- Manchester slicer -------------------------

bool s_radioReady = false;
bool s_capturing = false;
uint32_t s_decodeRows = 0;
uint32_t s_decodeFrames = 0;
ManchesterSlicer s_slicer;

// Receives each completed bit row from the slicer.
void onRow(const uint8_t* bits, int bitCount, void*) {
    if (bitCount < 64) {
        return;
    }
    s_decodeRows++;
    TpmsFrame frame;
    if (!tpmsDecodeFrame(bits, bitCount, frame)) {
        return;
    }
    s_decodeFrames++;

    SensorReading reading;
    reading.setId(frame.id);
    reading.setProtocol(frame.protocol);
    reading.setFreqMhz((float)TPMS_RF_FREQ_KHZ / 1000.0f);
    reading.setPressureKpa(frame.pressureKpa);
    reading.setTempC(frame.tempC);
    if (frame.hasBatteryOk) {
        reading.setBatteryOk(frame.batteryOk);
    }
    tpmsDecoderReport(reading);
}

void resetCapture() {
    portENTER_CRITICAL(&s_edgeMux);
    s_edgeHead = 0;
    s_edgeTail = 0;
    s_edgeDropCount = 0;
    portEXIT_CRITICAL(&s_edgeMux);
    s_slicer.reset();
#if TPMS_DEBUG_EDGES
    debugResetEdges();
#endif
}

void startCapture() {
    ccStrobe(0x36);  // SIDLE
    ccStrobe(0x3A);  // SFRX
    ccStrobe(0x3B);  // SFTX
    ccStrobe(0x34);  // SRX
    resetCapture();
    attachInterrupt(digitalPinToInterrupt(kGdo0Pin), onGdo0Edge, CHANGE);
    s_capturing = true;
}

void stopCapture() {
    detachInterrupt(digitalPinToInterrupt(kGdo0Pin));
    ccStrobe(0x36);  // SIDLE
    s_capturing = false;
    resetCapture();
}

void processCapturedEdges() {
    for (int count = 0; count < 128; count++) {
        Edge edge;
        portENTER_CRITICAL(&s_edgeMux);
        if (s_edgeTail == s_edgeHead) {
            portEXIT_CRITICAL(&s_edgeMux);
            break;
        }
        edge.timeUs = s_edgeRing[s_edgeTail].timeUs;
        edge.level = s_edgeRing[s_edgeTail].level;
        s_edgeTail = (uint16_t)((s_edgeTail + 1) & (kEdgeRingSize - 1));
        portEXIT_CRITICAL(&s_edgeMux);
        s_slicer.addEdge(edge.timeUs, edge.level);
#if TPMS_DEBUG_EDGES
        debugAddEdge(edge.timeUs, edge.level);
#endif
    }
}

bool hasCapturedEdges() {
    portENTER_CRITICAL(&s_edgeMux);
    bool pending = (s_edgeTail != s_edgeHead);
    portEXIT_CRITICAL(&s_edgeMux);
    return pending;
}

}  // namespace

bool tpmsDecoderReport(const SensorReading& reading) {
    return tpmsLinkPublish(reading);
}

bool tpmsDecoderIsReady() {
    return s_radioReady;
}

void tpmsDecoderGetDecodeCounts(uint32_t* rows, uint32_t* frames) {
    if (rows != nullptr) {
        *rows = s_decodeRows;
    }
    if (frames != nullptr) {
        *frames = s_decodeFrames;
    }
}

void tpmsDecoderBegin() {
    SPI.begin(kSckPin, kMisoPin, kMosiPin, kCsnPin);
    pinMode(kCsnPin, OUTPUT);
    digitalWrite(kCsnPin, HIGH);
    pinMode(kGdo0Pin, INPUT);

    s_slicer.begin(onRow);
    resetCapture();
    s_radioReady = ccBegin();
    s_capturing = false;
}

void tpmsDecoderPoll() {
    bool scanning = tpmsLinkIsScanning();
    if (!s_radioReady || !scanning) {
        if (s_capturing) {
            stopCapture();
        }
        return;
    }
    if (!s_capturing) {
        startCapture();
    }

    processCapturedEdges();

    // Wait for the edge ring to drain before you decide the line is idle.
    if (!hasCapturedEdges()) {
        uint32_t now = (uint32_t)esp_timer_get_time();
        if (s_slicer.idleTimedOut(now)) {
            s_slicer.processIdle(now);
#if TPMS_DEBUG_EDGES
            // Read the count before USB printing. Edges dropped during the
            // print belong to the next capture block.
            debugPrintEdges(takeEdgeDropCount());
#endif
        }
    }
}
