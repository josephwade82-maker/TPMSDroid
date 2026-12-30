// Host test for the Manchester slicer. No board is needed.
// Run it with test/run_host_test.sh.

#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "tpms_frame_decode.h"
#include "tpms_manchester_slicer.h"

namespace {

const int kMaxEdges = 512;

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

struct Edge {
    uint32_t timeUs;
    uint8_t level;
};

struct BitRow {
    uint8_t bits[256] = {0};
    int bitCount = 0;
};

struct RowCapture {
    int count = 0;
    int longRowCount = 0;  // Rows with 64 bits or more.
    int bitCounts[4] = {0};
    uint8_t bits[4][256] = {{0}};
};

struct Lcg {
    uint32_t state;

    uint32_t next() {
        state = state * 1664525u + 1013904223u;
        return state;
    }

    int range(int low, int high) {
        return low + (int)(next() % (uint32_t)(high - low + 1));
    }
};

void onRow(const uint8_t* bits, int bitCount, void* context) {
    RowCapture* capture = (RowCapture*)context;
    if (bitCount >= 64) {
        capture->longRowCount++;
    }
    if (capture->count < 4) {
        int copy = bitCount;
        if (copy > 256) {
            copy = 256;
        }
        capture->bitCounts[capture->count] = copy;
        memcpy(capture->bits[capture->count], bits, (size_t)copy);
    }
    capture->count++;
}

// Converts a hex row to MSB-first bits. Stops after bitCount bits.
int hexToBits(const char* hex, int bitCount, uint8_t* bits) {
    int count = 0;
    for (const char* p = hex; *p != '\0' && count < bitCount; p++) {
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
        for (int shift = 3; shift >= 0 && count < bitCount; shift--) {
            bits[count++] = (uint8_t)((value >> shift) & 1);
        }
    }
    return count;
}

void loadRow(BitRow& row, const char* hex, int bitCount) {
    row.bitCount = hexToBits(hex, bitCount, row.bits);
}

// Builds the receiver edge list for a bit row.
// Each bit has two half bits of halfUs: 1 is high then low, 0 is low then high.
// Same-level half bits are merged into one segment.
int buildEdges(const uint8_t* bits, int bitCount, uint32_t halfUs,
               uint32_t startUs, Edge* edges) {
    int count = 0;
    uint32_t timeUs = startUs;
    bool haveLevel = false;
    uint8_t currentLevel = 0;

    for (int i = 0; i < bitCount; i++) {
        uint8_t first = bits[i] != 0 ? 1 : 0;
        uint8_t halves[2] = {first, (uint8_t)(first ? 0 : 1)};
        for (int h = 0; h < 2; h++) {
            uint8_t level = halves[h];
            if (!haveLevel || level != currentLevel) {
                haveLevel = true;
                currentLevel = level;
                edges[count++] = {timeUs, level};
            }
            timeUs += halfUs;
        }
    }
    return count;
}

void feedEdges(ManchesterSlicer& slicer, const Edge* edges, int edgeCount) {
    for (int i = 0; i < edgeCount; i++) {
        slicer.addEdge(edges[i].timeUs, edges[i].level);
    }
}

void endFrame(ManchesterSlicer& slicer, uint32_t lastEdgeUs) {
    uint32_t nowUs = lastEdgeUs + ManchesterSlicer::kIdleTimeoutUs + 1;
    if (slicer.idleTimedOut(nowUs)) {
        slicer.processIdle(nowUs);
    }
}

// Runs a fresh slicer over one edge list and ends with an idle gap.
RowCapture sliceEdges(const Edge* edges, int edgeCount) {
    RowCapture capture;
    ManchesterSlicer slicer;
    slicer.begin(onRow, &capture);
    feedEdges(slicer, edges, edgeCount);
    endFrame(slicer, edges[edgeCount - 1].timeUs);
    return capture;
}

bool rowMatches(const RowCapture& capture, int row, const uint8_t* bits, int bitCount) {
    if (row >= capture.count || capture.bitCounts[row] != bitCount) {
        return false;
    }
    return memcmp(capture.bits[row], bits, (size_t)bitCount) == 0;
}

// True when the edges build exactly one long row that matches the bits.
bool buildsRow(const uint8_t* bits, int bitCount, const Edge* edges, int edgeCount) {
    RowCapture capture = sliceEdges(edges, edgeCount);
    return capture.longRowCount == 1 && rowMatches(capture, 0, bits, bitCount);
}

// Moves each edge time after the first by up to maxJitterUs.
void addJitter(Edge* edges, int edgeCount, int maxJitterUs, uint32_t seed) {
    Lcg rng{seed};
    for (int i = 1; i < edgeCount; i++) {
        int delta = rng.range(-maxJitterUs, maxJitterUs);
        edges[i].timeUs = (uint32_t)((int32_t)edges[i].timeUs + delta);
    }
}

// Adds up to maxGlitches short level flips (below 20 us) inside long segments.
// The out array must hold at least cleanCount + 2 * maxGlitches edges.
int addGlitches(const Edge* clean, int cleanCount, uint32_t seed, int maxGlitches,
                Edge* out) {
    Lcg rng{seed};
    int count = 0;
    int added = 0;
    for (int i = 0; i < cleanCount; i++) {
        out[count++] = clean[i];
        if (i + 1 >= cleanCount || added >= maxGlitches) {
            continue;
        }
        uint32_t duration = clean[i + 1].timeUs - clean[i].timeUs;
        if (duration < 100 || (rng.next() & 1u) != 0) {
            continue;
        }
        int width = rng.range(3, 10);
        int offset = rng.range(25, (int)duration - 25 - width);
        uint32_t glitchStart = clean[i].timeUs + (uint32_t)offset;
        out[count++] = {glitchStart, (uint8_t)(clean[i].level ? 0 : 1)};
        out[count++] = {glitchStart + (uint32_t)width, clean[i].level};
        added++;
    }
    return count;
}

}  // namespace

int main() {
    BitRow rows[2];
    loadRow(rows[0], "00000000004c900073a2913401530a", 120);  // Schrader EG53MA4
    loadRow(rows[1], "0000000000004c90007849176600536d0", 130);  // GM-Aftermarket

    // Nominal row arrives and decodes to a frame.
    {
        Edge edges[kMaxEdges];
        int count = buildEdges(rows[0].bits, rows[0].bitCount, 123, 0, edges);
        RowCapture capture = sliceEdges(edges, count);
        check(capture.longRowCount == 1, "nominal row delivered");
        check(rowMatches(capture, 0, rows[0].bits, rows[0].bitCount), "nominal row matches");
        TpmsFrame frame;
        check(tpmsDecodeFrame(capture.bits[0], capture.bitCounts[0], frame),
              "nominal row decodes");
    }

    // Two frames split by idle time must produce two separate rows.
    {
        Edge edges1[kMaxEdges];
        Edge edges2[kMaxEdges];
        int count1 = buildEdges(rows[0].bits, rows[0].bitCount, 123, 1000, edges1);
        int count2 = buildEdges(rows[1].bits, rows[1].bitCount, 123, 22000, edges2);

        RowCapture capture;
        ManchesterSlicer slicer;
        slicer.begin(onRow, &capture);
        feedEdges(slicer, edges1, count1);
        endFrame(slicer, edges1[count1 - 1].timeUs);
        feedEdges(slicer, edges2, count2);
        endFrame(slicer, edges2[count2 - 1].timeUs);

        check(capture.longRowCount == 2, "two rows delivered");
        check(rowMatches(capture, 0, rows[0].bits, rows[0].bitCount), "first row matches");
        check(rowMatches(capture, 1, rows[1].bits, rows[1].bitCount), "second row matches");
    }

    // Half-bit time sweep across the usable tolerance range (93..140 us).
    {
        bool sweepOk = true;
        for (uint32_t halfUs = 93; halfUs <= 140 && sweepOk; halfUs++) {
            for (int r = 0; r < 2 && sweepOk; r++) {
                Edge edges[kMaxEdges];
                int count = buildEdges(rows[r].bits, rows[r].bitCount, halfUs, 0, edges);
                if (!buildsRow(rows[r].bits, rows[r].bitCount, edges, count)) {
                    printf("sweep failed: row=%d halfUs=%u\n", r, halfUs);
                    sweepOk = false;
                }
            }
        }
        check(sweepOk, "sweep 93..140 us builds published rows");

        // Just outside the usable range must fail.
        Edge edges[kMaxEdges];
        int count = buildEdges(rows[0].bits, rows[0].bitCount, 92, 0, edges);
        check(!buildsRow(rows[0].bits, rows[0].bitCount, edges, count), "92 us rejected");
        count = buildEdges(rows[1].bits, rows[1].bitCount, 141, 0, edges);
        check(!buildsRow(rows[1].bits, rows[1].bitCount, edges, count), "141 us rejected");
    }

    // Small edge timing jitter at fast, nominal, and slow half-bit times.
    {
        const uint32_t timings[] = {105, 123, 135};
        bool jitterOk = true;
        for (int t = 0; t < 3 && jitterOk; t++) {
            uint32_t halfUs = timings[t];
            int jitterUs = halfUs == 123 ? 8 : 5;
            for (int r = 0; r < 2 && jitterOk; r++) {
                for (uint32_t seed = 1; seed <= 3 && jitterOk; seed++) {
                    Edge edges[kMaxEdges];
                    int count = buildEdges(rows[r].bits, rows[r].bitCount, halfUs, 0, edges);
                    addJitter(edges, count, jitterUs, seed);
                    if (!buildsRow(rows[r].bits, rows[r].bitCount, edges, count)) {
                        printf("jitter failed: row=%d halfUs=%u seed=%u\n",
                               r, halfUs, seed);
                        jitterOk = false;
                    }
                }
            }
        }
        check(jitterOk, "jitter builds published rows");
    }

    // Short glitch noise inside waveform segments.
    {
        bool noiseOk = true;
        for (int r = 0; r < 2 && noiseOk; r++) {
            for (uint32_t seed = 1; seed <= 3 && noiseOk; seed++) {
                Edge clean[kMaxEdges];
                Edge noisy[kMaxEdges];
                int count = buildEdges(rows[r].bits, rows[r].bitCount, 123, 0, clean);
                int noisyCount = addGlitches(clean, count, seed, 6, noisy);
                if (noisyCount <= count ||
                    !buildsRow(rows[r].bits, rows[r].bitCount, noisy, noisyCount)) {
                    printf("noise failed: row=%d seed=%u\n", r, seed);
                    noiseOk = false;
                }
            }
        }
        check(noiseOk, "short glitches keep published rows");
    }

    // Idle timeout check.
    {
        RowCapture capture;
        ManchesterSlicer slicer;
        slicer.begin(onRow, &capture);
        check(!slicer.idleTimedOut(100000), "no idle before first edge");
        slicer.addEdge(1000, 1);
        check(!slicer.idleTimedOut(1000 + ManchesterSlicer::kIdleTimeoutUs),
              "not idle at timeout");
        check(slicer.idleTimedOut(1001 + ManchesterSlicer::kIdleTimeoutUs),
              "idle after timeout");
    }

    printf("tpms_manchester_slicer: %d passed, %d failed\n", s_passed, s_failed);
    return s_failed == 0 ? 0 : 1;
}
