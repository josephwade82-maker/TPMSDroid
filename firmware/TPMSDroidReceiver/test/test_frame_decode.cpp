// Host test for the 315 MHz frame decoder. No board is needed.
// Run it with test/run_host_test.sh.

#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "tpms_frame_decode.h"

namespace {

int s_passed = 0;
int s_failed = 0;

void check(bool condition, const char* name) {
    if (condition) {
        s_passed++;
    } else {
        s_failed++;
        printf("FAIL: %s\n", name);
    }
}

// Converts a hex row to MSB-first bits. Stops after bitCount bits.
int hexToBits(const char* hex, int bitCount, uint8_t* bits, int maxBits) {
    int count = 0;
    for (const char* p = hex; *p != '\0' && count < bitCount && count < maxBits; p++) {
        int value;
        if (*p >= '0' && *p <= '9') {
            value = *p - '0';
        } else if (*p >= 'A' && *p <= 'F') {
            value = *p - 'A' + 10;
        } else if (*p >= 'a' && *p <= 'f') {
            value = *p - 'a' + 10;
        } else {
            return -1;
        }
        for (int shift = 3; shift >= 0 && count < bitCount && count < maxBits; shift--) {
            bits[count++] = (uint8_t)((value >> shift) & 1);
        }
    }
    return count;
}

void expectReject(const char* name, const char* hex, int bitCount) {
    uint8_t bits[256];
    int len = hexToBits(hex, bitCount, bits, sizeof(bits));
    TpmsFrame frame;
    check(!tpmsDecodeFrame(bits, len, frame), name);
}

void expectEg53ma4(const char* name, const char* hex, int bitCount, const char* id,
                   float pressureKpa, float tempC) {
    uint8_t bits[256];
    int len = hexToBits(hex, bitCount, bits, sizeof(bits));
    TpmsFrame frame;
    bool ok = tpmsDecodeFrame(bits, len, frame);
    check(ok, name);
    if (!ok) {
        return;
    }
    check(strcmp(frame.protocol, "Schrader-EG53MA4") == 0, name);
    check(strcmp(frame.id, id) == 0, name);
    check(fabsf(frame.pressureKpa - pressureKpa) < 0.01f, name);
    check(fabsf(frame.tempC - tempC) < 0.01f, name);
    check(!frame.hasBatteryOk, name);
}

}  // namespace

int main() {
    // Schrader EG53MA4 120-bit row from rtl_433 (GM 13581558, 314.9 MHz).
    expectEg53ma4("EG53MA4 120-bit row",
                  "00000000004c900073a2913401530a", 120, "73A29134", 2.75f, 23.0f);

    // Schrader EG53MA4 113-bit row from rtl_433 (GM 13598773).
    expectEg53ma4("EG53MA4 113-bit row",
                  "000000004c9000314c1a1c0053e28", 113, "314C1A1C", 0.0f, 23.0f);

    // GM-Aftermarket 130-bit row from rtl_433.
    {
        uint8_t bits[256];
        int len = hexToBits("0000000000004c90007849176600536d0", 130, bits, sizeof(bits));
        TpmsFrame frame;
        bool ok = tpmsDecodeFrame(bits, len, frame);
        check(ok, "GM-Aftermarket 130-bit row");
        if (ok) {
            check(strcmp(frame.protocol, "GM-Aftermarket") == 0, "GM-Aftermarket protocol");
            check(strcmp(frame.id, "0078491766") == 0, "GM-Aftermarket id");
            check(fabsf(frame.pressureKpa - 0.0f) < 0.01f, "GM-Aftermarket pressure");
            check(fabsf(frame.tempC - 23.0f) < 0.01f, "GM-Aftermarket temp");
            check(frame.hasBatteryOk && frame.batteryOk, "GM-Aftermarket battery");
        }
    }

    // Bad checksum rows.
    expectReject("EG53MA4 bad checksum",
                 "00000000004c900073a2913401530b", 120);
    expectReject("GM-Aftermarket bad checksum",
                 "0000000000004c90007849176700536d0", 130);

    // Short rows.
    expectReject("short 16-bit row", "7FFF", 16);
    expectReject("short 79-bit row", "00000000009B2400A400", 79);

    printf("tpms_frame_decode: %d passed, %d failed\n", s_passed, s_failed);
    return s_failed == 0 ? 0 : 1;
}
