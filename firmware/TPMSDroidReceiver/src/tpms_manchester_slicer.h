#pragma once

#include <stdint.h>

// Builds bit rows from receiver edge times for OOK Manchester frames
// (the rtl_433 "OOK_PULSE_MANCHESTER_ZEROBIT" format).
// Each row starts with one zero bit, as the frame format requires.
class ManchesterSlicer {
public:
    // Row callback. bits[0] is the first bit, MSB style is not used here.
    typedef void (*RowHandler)(const uint8_t* bits, int bitCount, void* context);

    static const int kMaxRowBits = 192;
    static const uint32_t kIdleTimeoutUs = 3000;

    // Set the row handler and clear all state.
    void begin(RowHandler onRow, void* context = nullptr);

    // Clear the bit and timing state. The row handler stays set.
    void reset();

    // Add one receiver edge. timeUs is a free-running microsecond time.
    void addEdge(uint32_t timeUs, uint8_t level);

    // True when an edge was seen and no edge came in for longer than
    // kIdleTimeoutUs.
    bool idleTimedOut(uint32_t nowUs) const;

    // End the current row after the line stays quiet.
    void processIdle(uint32_t nowUs);

private:
    void addBit(uint8_t bit);
    void resetRow();
    void deliverRow();
    void processPair(uint32_t pulseUs, uint32_t gapUs);
    void emitSegment(uint8_t level, uint32_t durationUs);
    void addSegment(uint8_t level, uint32_t durationUs);

    RowHandler onRow_ = nullptr;
    void* context_ = nullptr;

    bool havePrevEdge_ = false;
    uint32_t prevEdgeUs_ = 0;
    uint8_t prevEdgeLevel_ = 0;
    uint32_t lastEdgeUs_ = 0;

    bool haveSegment_ = false;
    uint8_t segmentLevel_ = 0;
    uint32_t segmentUs_ = 0;

    bool havePulse_ = false;
    uint32_t pulseUs_ = 0;

    uint8_t bits_[kMaxRowBits] = {0};
    int bitCount_ = 0;
    uint32_t accumUs_ = 0;
};
