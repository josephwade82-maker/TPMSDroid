// Host test for the link text code: command framer, JSON command parsing,
// and sensor JSON output. No board is needed.
// Run it with test/run_host_test.sh.

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "tpms_link_text.h"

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

struct LineLog {
    int count = 0;
    char lines[8][256] = {{0}};
};

LineLog s_log;

void captureLine(const char* line) {
    if (s_log.count < 8) {
        strncpy(s_log.lines[s_log.count], line, sizeof(s_log.lines[0]) - 1);
        s_log.lines[s_log.count][sizeof(s_log.lines[0]) - 1] = '\0';
    }
    s_log.count++;
}

void resetLog() {
    s_log = LineLog();
}

void feedText(CommandFramer& framer, const char* text) {
    framer.feed((const uint8_t*)text, strlen(text), captureLine);
}

void setIdText(SensorReading& reading, const char* id) {
    strncpy(reading.id, id, sizeof(reading.id) - 1);
    reading.id[sizeof(reading.id) - 1] = '\0';
}

void expectInvalidId(const char* id, const char* name) {
    SensorReading reading;
    setIdText(reading, id);
    char out[kSensorJsonMaxLength];
    strcpy(out, "not empty");
    check(!formatSensorJson(reading, out, sizeof(out)), name);
    check(out[0] == '\0', name);
}

struct FixtureBlock {
    char name[64] = "";
    char kind[16] = "";
    char line[512] = "";
    char id[17] = "";

    bool hasRssi = false;
    int rssi = 0;
    bool hasFreqMhz = false;
    float freqMhz = 0.0f;
    bool hasProtocol = false;
    char protocol[25] = "";
    bool hasWheel = false;
    char wheel[9] = "";
    bool hasPressureKpa = false;
    float pressureKpa = 0.0f;
    bool hasTempC = false;
    float tempC = 0.0f;
    bool hasBatteryOk = false;
    bool batteryOk = false;

    bool cc1101Ready = false;
    uint32_t queueDrops = 0;
    uint32_t bleNotifyFailures = 0;
    uint32_t decodeRows = 0;
    uint32_t decodeFrames = 0;
};

void copyFixtureText(char* dest, size_t size, const char* source) {
    strncpy(dest, source, size - 1);
    dest[size - 1] = '\0';
}

void applyFixtureField(FixtureBlock& block, const char* key, const char* value) {
    if (strcmp(key, "name") == 0) {
        copyFixtureText(block.name, sizeof(block.name), value);
    } else if (strcmp(key, "kind") == 0) {
        copyFixtureText(block.kind, sizeof(block.kind), value);
    } else if (strcmp(key, "line") == 0) {
        copyFixtureText(block.line, sizeof(block.line), value);
    } else if (strcmp(key, "id") == 0) {
        copyFixtureText(block.id, sizeof(block.id), value);
    } else if (strcmp(key, "rssi") == 0) {
        block.hasRssi = true;
        block.rssi = (int)strtol(value, nullptr, 10);
    } else if (strcmp(key, "freqMhz") == 0) {
        block.hasFreqMhz = true;
        block.freqMhz = strtof(value, nullptr);
    } else if (strcmp(key, "protocol") == 0) {
        block.hasProtocol = true;
        copyFixtureText(block.protocol, sizeof(block.protocol), value);
    } else if (strcmp(key, "wheel") == 0) {
        block.hasWheel = true;
        copyFixtureText(block.wheel, sizeof(block.wheel), value);
    } else if (strcmp(key, "pressureKpa") == 0) {
        block.hasPressureKpa = true;
        block.pressureKpa = strtof(value, nullptr);
    } else if (strcmp(key, "tempC") == 0) {
        block.hasTempC = true;
        block.tempC = strtof(value, nullptr);
    } else if (strcmp(key, "batteryOk") == 0) {
        block.hasBatteryOk = true;
        block.batteryOk = strcmp(value, "true") == 0;
    } else if (strcmp(key, "cc1101Ready") == 0) {
        block.cc1101Ready = strcmp(value, "true") == 0;
    } else if (strcmp(key, "queueDrops") == 0) {
        block.queueDrops = (uint32_t)strtoul(value, nullptr, 10);
    } else if (strcmp(key, "bleNotifyFailures") == 0) {
        block.bleNotifyFailures = (uint32_t)strtoul(value, nullptr, 10);
    } else if (strcmp(key, "decodeRows") == 0) {
        block.decodeRows = (uint32_t)strtoul(value, nullptr, 10);
    } else if (strcmp(key, "decodeFrames") == 0) {
        block.decodeFrames = (uint32_t)strtoul(value, nullptr, 10);
    }
}

void checkFixtureBlock(const FixtureBlock& block) {
    const char* name = block.name[0] != '\0' ? block.name : "shared fixture";
    char expectedLine[kSensorJsonMaxLength + 2];
    snprintf(expectedLine, sizeof(expectedLine), "%s\n", block.line);
    char out[kSensorJsonMaxLength];

    if (strcmp(block.kind, "sensor") == 0) {
        SensorReading reading;
        setIdText(reading, block.id);
        if (block.hasRssi) {
            reading.hasRssi = true;
            reading.rssi = (int16_t)block.rssi;
        }
        if (block.hasFreqMhz) {
            reading.hasFreqMhz = true;
            reading.freqMhz = block.freqMhz;
        }
        if (block.hasProtocol) {
            reading.hasProtocol = true;
            copyFixtureText(reading.protocol, sizeof(reading.protocol), block.protocol);
        }
        if (block.hasWheel) {
            reading.hasWheel = true;
            copyFixtureText(reading.wheel, sizeof(reading.wheel), block.wheel);
        }
        if (block.hasPressureKpa) {
            reading.hasPressureKpa = true;
            reading.pressureKpa = block.pressureKpa;
        }
        if (block.hasTempC) {
            reading.hasTempC = true;
            reading.tempC = block.tempC;
        }
        if (block.hasBatteryOk) {
            reading.hasBatteryOk = true;
            reading.batteryOk = block.batteryOk;
        }
        bool ok = formatSensorJson(reading, out, sizeof(out));
        if (!ok || strcmp(out, expectedLine) != 0) {
            printf("sensor fixture mismatch: %s\n  expected: %s  got: %s\n",
                   name, expectedLine, out);
        }
        check(ok && strcmp(out, expectedLine) == 0, name);
        return;
    }

    if (strcmp(block.kind, "status") == 0) {
        ReceiverStatus status;
        status.cc1101Ready = block.cc1101Ready;
        status.queueDrops = block.queueDrops;
        status.bleNotifyFailures = block.bleNotifyFailures;
        status.decodeRows = block.decodeRows;
        status.decodeFrames = block.decodeFrames;
        bool ok = formatStatusJson(status, out, sizeof(out));
        if (!ok || strcmp(out, expectedLine) != 0) {
            printf("status fixture mismatch: %s\n  expected: %s  got: %s\n",
                   name, expectedLine, out);
        }
        check(ok && strcmp(out, expectedLine) == 0, name);
        return;
    }

    printf("unknown fixture kind: %s (%s)\n", block.kind, name);
    check(false, name);
}

void runSharedFixtures(const char* path) {
    FILE* file = fopen(path, "r");
    check(file != nullptr, "shared fixture file opens");
    if (file == nullptr) {
        printf("cannot open shared fixture file: %s\n", path);
        return;
    }

    FixtureBlock block;
    bool haveBlock = false;
    int blocks = 0;
    char line[1024];
    while (fgets(line, sizeof(line), file) != nullptr) {
        size_t len = strlen(line);
        while (len > 0 && (line[len - 1] == '\n' || line[len - 1] == '\r')) {
            line[--len] = '\0';
        }
        if (line[0] == '\0') {
            if (haveBlock) {
                checkFixtureBlock(block);
                blocks++;
                block = FixtureBlock();
                haveBlock = false;
            }
            continue;
        }
        if (line[0] == '#') {
            continue;
        }
        char* equals = strchr(line, '=');
        if (equals == nullptr) {
            continue;
        }
        *equals = '\0';
        applyFixtureField(block, line, equals + 1);
        haveBlock = true;
    }
    if (haveBlock) {
        checkFixtureBlock(block);
        blocks++;
    }
    fclose(file);
    check(blocks >= 4, "shared fixture block count");
}

}  // namespace

int main() {
    // ------------------------- CommandFramer -------------------------

    // Two lines in one chunk.
    {
        CommandFramer framer;
        resetLog();
        feedText(framer, "{\"type\":\"cmd\",\"action\":\"start\"}\n"
                         "{\"type\":\"cmd\",\"action\":\"stop\"}\n");
        check(s_log.count == 2, "framer two lines");
        check(strcmp(s_log.lines[0], "{\"type\":\"cmd\",\"action\":\"start\"}") == 0,
              "framer first line");
        check(strcmp(s_log.lines[1], "{\"type\":\"cmd\",\"action\":\"stop\"}") == 0,
              "framer second line");
    }

    // Carriage return and empty lines are ignored.
    {
        CommandFramer framer;
        resetLog();
        feedText(framer, "\n\r\n{\"type\":\"cmd\",\"action\":\"start\"}\r\n\n");
        check(s_log.count == 1, "framer skips empty lines");
        check(strcmp(s_log.lines[0], "{\"type\":\"cmd\",\"action\":\"start\"}") == 0,
              "framer strips carriage return");
    }

    // A line split across many feeds arrives once.
    {
        CommandFramer framer;
        resetLog();
        const char* line = "{\"type\":\"cmd\",\"action\":\"start\"}\n";
        for (size_t i = 0; i < strlen(line); i++) {
            uint8_t byte = (uint8_t)line[i];
            framer.feed(&byte, 1, captureLine);
        }
        check(s_log.count == 1, "framer partial feed count");
        check(strcmp(s_log.lines[0], "{\"type\":\"cmd\",\"action\":\"start\"}") == 0,
              "framer partial feed line");
    }

    // A line of the maximum length is kept.
    {
        CommandFramer framer;
        resetLog();
        char maxLine[CommandFramer::kMaxCommandLength + 1];
        memset(maxLine, 'a', CommandFramer::kMaxCommandLength);
        maxLine[CommandFramer::kMaxCommandLength] = '\0';
        feedText(framer, maxLine);
        feedText(framer, "\n");
        check(s_log.count == 1, "framer max line delivered");
        check(strlen(s_log.lines[0]) == CommandFramer::kMaxCommandLength,
              "framer max line length");
    }

    // A line one byte too long is dropped until the next newline.
    {
        CommandFramer framer;
        resetLog();
        char tooLong[CommandFramer::kMaxCommandLength + 2];
        memset(tooLong, 'b', CommandFramer::kMaxCommandLength + 1);
        tooLong[CommandFramer::kMaxCommandLength + 1] = '\0';
        feedText(framer, tooLong);
        feedText(framer, "\n{\"type\":\"cmd\",\"action\":\"stop\"}\n");
        check(s_log.count == 1, "framer drops overlong line");
        check(strcmp(s_log.lines[0], "{\"type\":\"cmd\",\"action\":\"stop\"}") == 0,
              "framer recovers after overlong line");
    }

    // Null data and null handler are safe.
    {
        CommandFramer framer;
        resetLog();
        framer.feed(nullptr, 5, captureLine);
        framer.feed((const uint8_t*)"x\n", 2, nullptr);
        check(s_log.count == 0, "framer null inputs ignored");
    }

    // ------------------------- parseCommandLine -------------------------

    check(parseCommandLine("{\"type\":\"cmd\",\"action\":\"start\"}") == kCommandStart,
          "parse start");
    check(parseCommandLine("{\"type\":\"cmd\",\"action\":\"stop\"}") == kCommandStop,
          "parse stop");
    check(parseCommandLine("{ \"action\" : \"stop\" , \"type\" : \"cmd\" }") == kCommandStop,
          "parse spaces and field order");
    check(parseCommandLine("{\t\"type\"\t:\t\"cmd\",\t\"action\":\t\"start\"\t}") == kCommandStart,
          "parse tabs");
    check(parseCommandLine("{\"type\":\"cmd\",\"action\":\"start\",\"extra\":1}") == kCommandStart,
          "parse extra field");
    check(parseCommandLine(nullptr) == kCommandNone, "parse null");
    check(parseCommandLine("") == kCommandNone, "parse empty");
    check(parseCommandLine("{}") == kCommandNone, "parse empty object");
    check(parseCommandLine("{\"type\":\"sensor\",\"action\":\"start\"}") == kCommandNone,
          "parse wrong type");
    check(parseCommandLine("{\"type\":\"cmd\"}") == kCommandNone, "parse missing action");
    check(parseCommandLine("{\"type\":\"cmd\",\"action\":\"pause\"}") == kCommandNone,
          "parse unknown action");
    check(parseCommandLine("{\"type\":\"cmd\",\"action\":\"start}") == kCommandNone,
          "parse unclosed string");
    check(parseCommandLine("{\"type\":1,\"action\":\"start\"}") == kCommandNone,
          "parse non-string type");
    check(parseCommandLine("{\"type\":\"cmd\",\"action\":\"st\\\"art\"}") == kCommandNone,
          "parse escaped quote");

    // ------------------------- formatSensorJson -------------------------

    const char* minimalLine = "{\"type\":\"sensor\",\"id\":\"A1B2C3D4\"}\n";
    // Shared fixtures cover the minimal, full, and negative-number sensor lines.

    // JSON string escaping for protocol and wheel.
    {
        SensorReading reading;
        setIdText(reading, "ABCDEF12");
        const char rawProtocol[] = {'A', '"', '\\', 'B', '\n', '\t', '\r', '\b', '\f',
                                    '\x01', '\0'};
        memcpy(reading.protocol, rawProtocol, sizeof(rawProtocol));
        reading.hasProtocol = true;
        strcpy(reading.wheel, "R\"R");
        reading.hasWheel = true;
        char out[kSensorJsonMaxLength];
        check(formatSensorJson(reading, out, sizeof(out)), "json escaping");
        const char* expected =
            "{\"type\":\"sensor\",\"id\":\"ABCDEF12\","
            "\"protocol\":\"A\\\"\\\\B\\n\\t\\r\\b\\f\\u0001\","
            "\"wheel\":\"R\\\"R\"}\n";
        check(strcmp(out, expected) == 0, "json escaping text");
    }

    // Empty protocol and wheel strings are omitted.
    {
        SensorReading reading;
        setIdText(reading, "A1B2C3D4");
        reading.hasProtocol = true;
        reading.protocol[0] = '\0';
        reading.hasWheel = true;
        reading.wheel[0] = '\0';
        char out[kSensorJsonMaxLength];
        check(formatSensorJson(reading, out, sizeof(out)), "json empty strings omitted");
        check(strcmp(out, minimalLine) == 0, "json empty strings text");
    }

    // A long but valid reading fits in kSensorJsonMaxLength.
    {
        SensorReading reading;
        setIdText(reading, "A1B2C3D4E5F60708");
        reading.hasRssi = true;
        reading.rssi = -32768;
        reading.hasFreqMhz = true;
        reading.freqMhz = 315.0f;
        memset(reading.protocol, 'P', 24);
        reading.protocol[24] = '\0';
        reading.hasProtocol = true;
        memset(reading.wheel, 'W', 8);
        reading.wheel[8] = '\0';
        reading.hasWheel = true;
        reading.hasPressureKpa = true;
        reading.pressureKpa = 218.0f;
        reading.hasTempC = true;
        reading.tempC = -12.5f;
        reading.hasBatteryOk = true;
        reading.batteryOk = true;
        char out[kSensorJsonMaxLength];
        check(formatSensorJson(reading, out, sizeof(out)), "json max fields fit");
        check(strlen(out) < kSensorJsonMaxLength, "json max length");
    }

    // Invalid IDs are rejected and the output is empty.
    expectInvalidId("", "json reject empty id");
    expectInvalidId("ABC", "json reject short id");
    expectInvalidId("a1b2c3d4", "json reject lowercase id");
    expectInvalidId("G1B2C3D4", "json reject non-hex id");
    expectInvalidId("A1:B2:C3:D4", "json reject id with separator");
    expectInvalidId("A1 B2C3D4", "json reject id with space");
    {
        SensorReading reading;
        setIdText(reading, "A1B2C3D4E5F60708");
        char out[kSensorJsonMaxLength];
        check(formatSensorJson(reading, out, sizeof(out)), "json accept 16-char id");
    }

    // Small or missing buffers fail cleanly.
    {
        SensorReading reading;
        setIdText(reading, "A1B2C3D4");
        char out[kSensorJsonMaxLength];
        check(formatSensorJson(reading, out, sizeof(out)), "json minimal for buffer test");
        size_t needed = strlen(out);
        char exact[64];
        check(formatSensorJson(reading, exact, needed + 1), "json exact buffer fits");
        check(strcmp(out, exact) == 0, "json exact buffer text");
        char shortBuffer[64];
        strcpy(shortBuffer, "not empty");
        check(!formatSensorJson(reading, shortBuffer, needed), "json short buffer rejected");
        check(shortBuffer[0] == '\0', "json short buffer cleared");
        check(!formatSensorJson(reading, nullptr, 100), "json null buffer rejected");
        check(!formatSensorJson(reading, out, 0), "json zero buffer rejected");
    }

    // Status JSON buffer limits fail cleanly. Shared fixtures check the text.
    {
        ReceiverStatus status;
        status.cc1101Ready = true;
        char out[kSensorJsonMaxLength];
        char small[16];
        strcpy(small, "not empty");
        check(!formatStatusJson(status, small, sizeof(small)), "status short buffer rejected");
        check(small[0] == '\0', "status short buffer cleared");
        check(!formatStatusJson(status, nullptr, 100), "status null buffer rejected");
        check(!formatStatusJson(status, out, 0), "status zero buffer rejected");
    }

    // Shared fixtures live at the repo root. run_host_test.sh runs from this test folder.
    runSharedFixtures("../../../fixtures/link_lines.txt");

    printf("tpms_link_text: %d passed, %d failed\n", s_passed, s_failed);
    return s_failed == 0 ? 0 : 1;
}
