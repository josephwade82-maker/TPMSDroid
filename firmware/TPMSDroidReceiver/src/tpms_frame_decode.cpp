#include "tpms_frame_decode.h"

#include <stdio.h>

namespace {

// Frame sync is a run of zero bits. Schrader EG53MA4 sends 40 zero bits and
// GM-Aftermarket sends 48 zero bits at 315 MHz.
constexpr int kMinZeroRun = 24;
constexpr int kGmZeroRun = 45;
constexpr int kPayloadBits = 80;  // 10 bytes: flags, ID, pressure, temp, checksum.

uint8_t readByte(const uint8_t* bits, int pos) {
    uint8_t value = 0;
    for (int i = 0; i < 8; i++) {
        value = (uint8_t)((value << 1) | (bits[pos + i] & 1));
    }
    return value;
}

// Tries one payload start position.
// zeroRun is the length of the zero run before the payload.
bool decodeAt(const uint8_t* bits, int len, int start, int zeroRun, TpmsFrame& out) {
    if (start < 0 || len - start < kPayloadBits) {
        return false;
    }

    uint8_t b[kPayloadBits / 8];
    for (int i = 0; i < kPayloadBits / 8; i++) {
        b[i] = readByte(bits, start + i * 8);
    }

    // All known sensors send flags that start with 0x4c or 0x4d.
    if (b[0] != 0x4c && b[0] != 0x4d) {
        return false;
    }

    // Checksum: sum of bytes 0 to 8, modulo 256.
    uint8_t sum = 0;
    for (int i = 0; i < 9; i++) {
        sum = (uint8_t)(sum + b[i]);
    }
    if (sum != b[9]) {
        return false;
    }

    int tempC = (int)b[8] - 60;
    if (tempC < -50 || tempC > 125) {
        return false;
    }

    if (zeroRun >= kGmZeroRun) {
        // 16-bit flags, then a 5-byte ID (type prefix plus 4 ID bytes).
        uint64_t id = 0;
        for (int i = 2; i <= 6; i++) {
            id = (id << 8) | b[i];
        }
        if (id == 0) {
            return false;
        }
        snprintf(out.id, sizeof(out.id), "%010llX", (unsigned long long)id);
        out.protocol = "GM-Aftermarket";

        uint16_t flags = ((uint16_t)b[0] << 8) | b[1];
        out.hasBatteryOk = true;
        out.batteryOk = ((flags >> 5) & 1) == 0;
    } else {
        // 24-bit flags, then a 4-byte ID.
        uint32_t id = ((uint32_t)b[3] << 24) | ((uint32_t)b[4] << 16) |
                      ((uint32_t)b[5] << 8) | b[6];
        if (id == 0) {
            return false;
        }
        snprintf(out.id, sizeof(out.id), "%08lX", (unsigned long)id);
        out.protocol = "Schrader-EG53MA4";
        out.hasBatteryOk = false;
        out.batteryOk = false;
    }

    out.pressureKpa = b[7] * 2.75f;
    out.tempC = (float)tempC;
    return true;
}

}  // namespace

bool tpmsDecodeFrame(const uint8_t* bits, int len, TpmsFrame& out) {
    if (bits == nullptr || len < kMinZeroRun + kPayloadBits) {
        return false;
    }

    // Find the longest run of zero bits: this is the frame sync.
    // The payload starts with 0x4c or 0x4d, whose first bit is zero, so the
    // payload starts one bit before the end of the zero run.
    int bestEnd = 0;
    int bestLen = 0;
    int i = 0;
    while (i < len) {
        if (bits[i] != 0) {
            i++;
            continue;
        }
        int j = i;
        while (j < len && bits[j] == 0) {
            j++;
        }
        if (j - i > bestLen) {
            bestLen = j - i;
            bestEnd = j;
        }
        i = j;
    }
    if (bestLen < kMinZeroRun) {
        return false;
    }

    // Try the normal boundary first, then one bit later in case the leading
    // zero bit of the payload was not captured.
    if (decodeAt(bits, len, bestEnd - 1, bestLen, out)) {
        return true;
    }
    return decodeAt(bits, len, bestEnd, bestLen, out);
}
