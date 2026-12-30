#include "tpms_demo_decoder.h"

#if TPMS_DEMO_DECODER

#include <Arduino.h>

#include "tpms_decoder_hook.h"
#include "tpms_link.h"

static const uint32_t kDemoIntervalMs = 2500;
static uint32_t s_lastEventMs = 0;
static uint8_t s_demoIndex = 0;
static bool s_wasScanning = false;

void tpmsDemoDecoderBegin() {
    s_lastEventMs = millis();
    s_demoIndex = 0;
    s_wasScanning = false;
}

void tpmsDemoDecoderPoll() {
    if (!tpmsLinkIsScanning()) {
        s_wasScanning = false;
        return;
    }

    uint32_t now = millis();
    if (!s_wasScanning) {
        // Send the first demo reading on the first poll after "start".
        s_wasScanning = true;
        s_lastEventMs = now - kDemoIntervalMs;
    }
    if ((uint32_t)(now - s_lastEventMs) < kDemoIntervalMs) {
        return;
    }
    s_lastEventMs = now;

    SensorReading reading;
    switch (s_demoIndex % 4) {
        case 0:
            reading.setId("a1b2c3d4");
            reading.setRssi(-58);
            reading.setFreqMhz(315.0f);
            reading.setProtocol("Demo-TPMS");
            reading.setWheel("FL");
            reading.setPressureKpa(218.0f);
            reading.setTempC(24.0f);
            reading.setBatteryOk(true);
            break;
        case 1:
            reading.setId("1a2b3c4d");
            reading.setRssi(-66);
            reading.setFreqMhz(315.0f);
            reading.setProtocol("Demo-TPMS");
            reading.setWheel("FR");
            reading.setPressureKpa(215.5f);
            reading.setTempC(25.5f);
            reading.setBatteryOk(true);
            break;
        case 2:
            reading.setId("deadbeef01");
            reading.setRssi(-74);
            reading.setFreqMhz(315.0f);
            reading.setProtocol("Demo-TPMS");
            reading.setWheel("RL");
            reading.setPressureKpa(240.0f);
            reading.setTempC(26.0f);
            reading.setBatteryOk(false);
            break;
        default:
            reading.setId("0f1e2d3c");
            reading.setRssi(-81);
            reading.setFreqMhz(315.0f);
            reading.setProtocol("Demo-TPMS");
            reading.setWheel("RR");
            reading.setPressureKpa(222.5f);
            reading.setTempC(23.5f);
            reading.setBatteryOk(true);
            break;
    }

    tpmsDecoderReport(reading);
    s_demoIndex++;
}

#endif
