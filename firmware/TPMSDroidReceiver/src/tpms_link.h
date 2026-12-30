#pragma once

#include <stdint.h>

// One decoded TPMS transmission.
// The 315 MHz decoder fills the fields it has and leaves the rest unset.
struct SensorReading {
    char id[17] = {0};  // Compact uppercase hex ID, 4 to 16 characters. Use setId().

    bool hasRssi = false;
    int16_t rssi = 0;  // dBm

    bool hasFreqMhz = false;
    float freqMhz = 0.0f;  // MHz

    bool hasProtocol = false;
    char protocol[25] = {0};  // Up to 24 characters.

    bool hasWheel = false;
    char wheel[9] = {0};  // Up to 8 characters, for example "FL".

    bool hasPressureKpa = false;
    float pressureKpa = 0.0f;  // kPa

    bool hasTempC = false;
    float tempC = 0.0f;  // Degrees Celsius

    bool hasBatteryOk = false;
    bool batteryOk = false;

    void setId(const char* value);
    void setRssi(int value);
    void setFreqMhz(float value);
    void setProtocol(const char* value);
    void setWheel(const char* value);
    void setPressureKpa(float value);
    void setTempC(float value);
    void setBatteryOk(bool value);
};

// Start the BLE UART (NUS) link and the USB serial link.
void tpmsLinkBegin();

// Process USB commands and send queued sensor events.
// Call this often from loop().
void tpmsLinkLoop();

// True while the app has scanning enabled: after a "start" command and before
// a "stop" command or a BLE disconnect.
// The decoder can use this to run its work only while scanning is enabled.
bool tpmsLinkIsScanning();

// Decoder hook: queue one decoded sensor reading for the link code.
// Call from a normal task or from loop(), never from an ISR.
// Returns true when the reading entered the send queue.
// The link drops the reading if scanning is stopped or was stopped after queueing.
bool tpmsLinkPublish(const SensorReading& reading);
