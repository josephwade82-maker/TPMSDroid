#pragma once

#include <stdint.h>

// One decoded 315 MHz TPMS frame.
struct TpmsFrame {
    const char* protocol = "";  // Static string, for example "Schrader-EG53MA4".
    char id[17] = {0};          // Uppercase hex ID, 4 to 16 characters.

    float pressureKpa = 0.0f;
    float tempC = 0.0f;

    bool hasBatteryOk = false;
    bool batteryOk = false;
};

// Decodes one Manchester bit row from the 315 MHz TPMS frame family.
// bits[0] is the hardcoded leading zero bit from the bit slicer, MSB first.
// Returns true when the row contains a valid frame with a good checksum.
bool tpmsDecodeFrame(const uint8_t* bits, int len, TpmsFrame& out);
