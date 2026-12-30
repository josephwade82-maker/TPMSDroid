#include "tpms_link_text.h"

#include <stdio.h>
#include <string.h>

void CommandFramer::feed(const uint8_t* data, size_t length, LineHandler onLine) {
    if (data == nullptr || onLine == nullptr) {
        return;
    }
    for (size_t i = 0; i < length; i++) {
        char c = (char)data[i];
        if (c == '\n') {
            if (!dropping_ && lineLength_ > 0) {
                buffer_[lineLength_] = '\0';
                onLine(buffer_);
            }
            lineLength_ = 0;
            dropping_ = false;
        } else if (c == '\r' || dropping_) {
            // Ignore carriage returns and overflowed data.
        } else if (lineLength_ >= kMaxCommandLength) {
            lineLength_ = 0;
            dropping_ = true;
        } else {
            buffer_[lineLength_++] = c;
        }
    }
}

namespace {

// Reads a string value from a flat JSON object. Returns false when the key is
// missing, the value is not a string, or the string is not closed.
bool readJsonStringField(const char* line, const char* key, char* out, size_t outSize) {
    char pattern[24];
    snprintf(pattern, sizeof(pattern), "\"%s\"", key);
    const char* p = strstr(line, pattern);
    if (p == nullptr) {
        return false;
    }
    p += strlen(pattern);
    while (*p == ' ' || *p == '\t') {
        p++;
    }
    if (*p != ':') {
        return false;
    }
    p++;
    while (*p == ' ' || *p == '\t') {
        p++;
    }
    if (*p != '"') {
        return false;
    }
    p++;

    size_t n = 0;
    while (*p != '\0' && *p != '"') {
        if (*p == '\\' && p[1] != '\0') {
            p++;
        }
        if (n + 1 < outSize) {
            out[n++] = *p;
        }
        p++;
    }
    if (*p != '"') {
        return false;
    }
    out[n] = '\0';
    return true;
}

// Checks the compact uppercase ID that setId() stores.
bool isValidSensorId(const char* id) {
    size_t n = strlen(id);
    if (n < 4 || n > 16) {
        return false;
    }
    for (size_t i = 0; i < n; i++) {
        char c = id[i];
        bool isHex = (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F');
        if (!isHex) {
            return false;
        }
    }
    return true;
}

bool appendChar(char* out, size_t outSize, size_t& length, char c) {
    if (length + 1 >= outSize) {
        return false;
    }
    out[length++] = c;
    return true;
}

bool appendText(char* out, size_t outSize, size_t& length, const char* text) {
    while (*text != '\0') {
        if (!appendChar(out, outSize, length, *text)) {
            return false;
        }
        text++;
    }
    return true;
}

bool appendJsonString(char* out, size_t outSize, size_t& length, const char* value) {
    if (!appendChar(out, outSize, length, '"')) {
        return false;
    }
    if (value != nullptr) {
        for (const char* p = value; *p != '\0'; p++) {
            unsigned char c = (unsigned char)*p;
            bool ok = true;
            switch (c) {
                case '"':
                    ok = appendText(out, outSize, length, "\\\"");
                    break;
                case '\\':
                    ok = appendText(out, outSize, length, "\\\\");
                    break;
                case '\b':
                    ok = appendText(out, outSize, length, "\\b");
                    break;
                case '\f':
                    ok = appendText(out, outSize, length, "\\f");
                    break;
                case '\n':
                    ok = appendText(out, outSize, length, "\\n");
                    break;
                case '\r':
                    ok = appendText(out, outSize, length, "\\r");
                    break;
                case '\t':
                    ok = appendText(out, outSize, length, "\\t");
                    break;
                default:
                    if (c < 0x20) {
                        char escaped[8];
                        snprintf(escaped, sizeof(escaped), "\\u%04x", (unsigned)c);
                        ok = appendText(out, outSize, length, escaped);
                    } else {
                        ok = appendChar(out, outSize, length, (char)c);
                    }
                    break;
            }
            if (!ok) {
                return false;
            }
        }
    }
    return appendChar(out, outSize, length, '"');
}

bool appendInt(char* out, size_t outSize, size_t& length, int value) {
    char number[16];
    snprintf(number, sizeof(number), "%d", value);
    return appendText(out, outSize, length, number);
}

bool appendOneDecimal(char* out, size_t outSize, size_t& length, float value) {
    char number[64];
    int written = snprintf(number, sizeof(number), "%.1f", (double)value);
    if (written < 0 || (size_t)written >= sizeof(number)) {
        return false;
    }
    return appendText(out, outSize, length, number);
}

bool appendUnsigned(char* out, size_t outSize, size_t& length, uint32_t value) {
    char number[12];
    snprintf(number, sizeof(number), "%u", (unsigned)value);
    return appendText(out, outSize, length, number);
}

}  // namespace

CommandAction parseCommandLine(const char* line) {
    if (line == nullptr) {
        return kCommandNone;
    }
    char type[12];
    if (!readJsonStringField(line, "type", type, sizeof(type))) {
        return kCommandNone;
    }
    if (strcmp(type, "cmd") != 0) {
        return kCommandNone;
    }

    char action[12];
    if (!readJsonStringField(line, "action", action, sizeof(action))) {
        return kCommandNone;
    }
    if (strcmp(action, "start") == 0) {
        return kCommandStart;
    }
    if (strcmp(action, "stop") == 0) {
        return kCommandStop;
    }
    return kCommandNone;
}

bool formatSensorJson(const SensorReading& reading, char* out, size_t outSize) {
    if (out == nullptr || outSize == 0) {
        return false;
    }
    out[0] = '\0';
    if (!isValidSensorId(reading.id)) {
        return false;
    }

    size_t length = 0;
    bool ok = appendText(out, outSize, length, "{\"type\":\"sensor\",\"id\":\"") &&
              appendText(out, outSize, length, reading.id) &&
              appendChar(out, outSize, length, '"');

    if (ok && reading.hasRssi) {
        ok = appendText(out, outSize, length, ",\"rssi\":") &&
             appendInt(out, outSize, length, (int)reading.rssi);
    }
    if (ok && reading.hasFreqMhz) {
        ok = appendText(out, outSize, length, ",\"freqMhz\":") &&
             appendOneDecimal(out, outSize, length, reading.freqMhz);
    }
    if (ok && reading.hasProtocol && reading.protocol[0] != '\0') {
        ok = appendText(out, outSize, length, ",\"protocol\":") &&
             appendJsonString(out, outSize, length, reading.protocol);
    }
    if (ok && reading.hasWheel && reading.wheel[0] != '\0') {
        ok = appendText(out, outSize, length, ",\"wheel\":") &&
             appendJsonString(out, outSize, length, reading.wheel);
    }
    if (ok && reading.hasPressureKpa) {
        ok = appendText(out, outSize, length, ",\"pressureKpa\":") &&
             appendOneDecimal(out, outSize, length, reading.pressureKpa);
    }
    if (ok && reading.hasTempC) {
        ok = appendText(out, outSize, length, ",\"tempC\":") &&
             appendOneDecimal(out, outSize, length, reading.tempC);
    }
    if (ok && reading.hasBatteryOk) {
        ok = appendText(out, outSize, length, ",\"batteryOk\":") &&
             appendText(out, outSize, length, reading.batteryOk ? "true" : "false");
    }
    if (ok) {
        ok = appendText(out, outSize, length, "}\n");
    }
    if (!ok) {
        out[0] = '\0';
        return false;
    }
    out[length] = '\0';
    return true;
}

bool formatStatusJson(const ReceiverStatus& status, char* out, size_t outSize) {
    if (out == nullptr || outSize == 0) {
        return false;
    }
    out[0] = '\0';

    size_t length = 0;
    bool ok = appendText(out, outSize, length, "{\"type\":\"status\",\"cc1101Ready\":") &&
              appendText(out, outSize, length, status.cc1101Ready ? "true" : "false") &&
              appendText(out, outSize, length, ",\"queueDrops\":") &&
              appendUnsigned(out, outSize, length, status.queueDrops) &&
              appendText(out, outSize, length, ",\"bleNotifyFailures\":") &&
              appendUnsigned(out, outSize, length, status.bleNotifyFailures) &&
              appendText(out, outSize, length, ",\"decodeRows\":") &&
              appendUnsigned(out, outSize, length, status.decodeRows) &&
              appendText(out, outSize, length, ",\"decodeFrames\":") &&
              appendUnsigned(out, outSize, length, status.decodeFrames) &&
              appendText(out, outSize, length, "}\n");
    if (!ok) {
        out[0] = '\0';
        return false;
    }
    out[length] = '\0';
    return true;
}
