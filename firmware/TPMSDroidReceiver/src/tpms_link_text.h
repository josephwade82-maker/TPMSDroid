#pragma once

#include <stddef.h>
#include <stdint.h>

#include "tpms_link.h"

// Collects one line at a time from a byte stream. Lines longer than
// kMaxCommandLength are dropped until the next newline.
class CommandFramer {
public:
    typedef void (*LineHandler)(const char* line);
    static const size_t kMaxCommandLength = 160;

    void feed(const uint8_t* data, size_t length, LineHandler onLine);

private:
    char buffer_[kMaxCommandLength + 1] = {0};
    size_t lineLength_ = 0;
    bool dropping_ = false;
};

enum CommandAction {
    kCommandNone = 0,
    kCommandStart,
    kCommandStop,
};

// Reads one JSON command line: {"type":"cmd","action":"start"} or "stop".
// Returns kCommandNone for any other text.
CommandAction parseCommandLine(const char* line);

// Recommended buffer size for one sensor JSON line, including the final '\n'.
static const size_t kSensorJsonMaxLength = 512;

// Builds one sensor JSON line, including the final '\n'.
// Returns false and sets out[0] to '\0' when the ID is not valid compact
// uppercase hex, or when the buffer is too small.
bool formatSensorJson(const SensorReading& reading, char* out, size_t outSize);

// Receiver health counters for the optional status message.
struct ReceiverStatus {
    bool cc1101Ready = false;
    uint32_t queueDrops = 0;
    uint32_t bleNotifyFailures = 0;
    uint32_t decodeRows = 0;
    uint32_t decodeFrames = 0;
};

// Builds one status JSON line, including the final '\n'.
// Returns false and sets out[0] to '\0' when the buffer is too small.
bool formatStatusJson(const ReceiverStatus& status, char* out, size_t outSize);
