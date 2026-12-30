#include "tpms_manchester_slicer.h"

namespace {

// Manchester half-symbol is about 120 us for GM/Schrader 315 MHz TPMS.
constexpr uint32_t kShortUs = 123;
constexpr uint32_t kToleranceUs = 35;
constexpr uint32_t kMinUs = kShortUs - kToleranceUs;
constexpr uint32_t kMaxUs = kShortUs * 2 + kToleranceUs;
constexpr uint32_t kDecisionUs = (uint32_t)(kShortUs * 1.5f);
constexpr uint32_t kGlitchUs = 20;
constexpr uint32_t kEndGapUs = 300;

}  // namespace

void ManchesterSlicer::begin(RowHandler onRow, void* context) {
    onRow_ = onRow;
    context_ = context;
    reset();
}

void ManchesterSlicer::reset() {
    havePrevEdge_ = false;
    prevEdgeUs_ = 0;
    prevEdgeLevel_ = 0;
    lastEdgeUs_ = 0;

    haveSegment_ = false;
    segmentLevel_ = 0;
    segmentUs_ = 0;

    havePulse_ = false;
    pulseUs_ = 0;

    resetRow();
}

void ManchesterSlicer::addBit(uint8_t bit) {
    if (bitCount_ < kMaxRowBits) {
        bits_[bitCount_++] = bit;
    }
}

// Each row starts with one zero bit.
void ManchesterSlicer::resetRow() {
    bitCount_ = 0;
    addBit(0);
    accumUs_ = 0;
}

void ManchesterSlicer::deliverRow() {
    // A row with only the leading zero bit has no data.
    if (onRow_ != nullptr && bitCount_ > 1) {
        onRow_(bits_, bitCount_, context_);
    }
}

// Takes one high pulse and the low gap after it.
void ManchesterSlicer::processPair(uint32_t pulseUs, uint32_t gapUs) {
    if (pulseUs < kMinUs || pulseUs > kMaxUs) {
        deliverRow();
        resetRow();
        return;
    }
    if (pulseUs + accumUs_ > kDecisionUs) {
        addBit(1);
        accumUs_ = 0;
    } else {
        accumUs_ += pulseUs;
    }

    if (gapUs < kMinUs) {
        deliverRow();
        resetRow();
        return;
    }
    if (gapUs > kMaxUs) {
        addBit(0);
        deliverRow();
        resetRow();
        return;
    }
    if (gapUs + accumUs_ > kDecisionUs) {
        addBit(0);
        accumUs_ = 0;
    } else {
        accumUs_ += gapUs;
    }
}

void ManchesterSlicer::emitSegment(uint8_t level, uint32_t durationUs) {
    if (level != 0) {
        pulseUs_ = durationUs;
        havePulse_ = true;
    } else if (havePulse_) {
        processPair(pulseUs_, durationUs);
        havePulse_ = false;
    }
}

void ManchesterSlicer::addSegment(uint8_t level, uint32_t durationUs) {
    if (durationUs == 0) {
        return;
    }
    if (!haveSegment_) {
        segmentLevel_ = level;
        segmentUs_ = durationUs;
        haveSegment_ = true;
        return;
    }
    if (level == segmentLevel_) {
        segmentUs_ += durationUs;
        return;
    }
    if (durationUs < kGlitchUs) {
        // Merge a very short glitch into the current level.
        segmentUs_ += durationUs;
        return;
    }
    if (segmentUs_ < kGlitchUs) {
        segmentLevel_ = level;
        segmentUs_ += durationUs;
        return;
    }
    emitSegment(segmentLevel_, segmentUs_);
    segmentLevel_ = level;
    segmentUs_ = durationUs;
}

void ManchesterSlicer::addEdge(uint32_t timeUs, uint8_t level) {
    lastEdgeUs_ = timeUs;
    if (!havePrevEdge_) {
        prevEdgeUs_ = timeUs;
        prevEdgeLevel_ = level;
        havePrevEdge_ = true;
        return;
    }
    addSegment(prevEdgeLevel_, timeUs - prevEdgeUs_);
    prevEdgeUs_ = timeUs;
    prevEdgeLevel_ = level;
}

bool ManchesterSlicer::idleTimedOut(uint32_t nowUs) const {
    return havePrevEdge_ && (uint32_t)(nowUs - lastEdgeUs_) > kIdleTimeoutUs;
}

void ManchesterSlicer::processIdle(uint32_t nowUs) {
    if (!havePrevEdge_) {
        return;
    }
    addSegment(prevEdgeLevel_, nowUs - prevEdgeUs_);
    prevEdgeUs_ = nowUs;
    if (haveSegment_) {
        emitSegment(segmentLevel_, segmentUs_);
        haveSegment_ = false;
    }
    if (havePulse_) {
        processPair(pulseUs_, kEndGapUs);
        havePulse_ = false;
    }
    deliverRow();
    resetRow();
    havePrevEdge_ = false;
}
