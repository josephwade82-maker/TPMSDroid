// Replays saved GDO0 edge times and levels through the Manchester slicer and
// the frame decoder. No board is needed.
//
// Usage: replay_edges <capture-file>
//        replay_edges -            (read from standard input)
//
// Input lines:
//   E <timeUs> <level>   one edge, level is 0 or 1
// All other lines (comments, header lines, JSON sensor lines) are ignored.

#include <errno.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "tpms_frame_decode.h"
#include "tpms_manchester_slicer.h"

namespace {

struct ReplayState {
    int rows = 0;
    int shortRows = 0;
    int frames = 0;
};

void printBits(const uint8_t* bits, int bitCount) {
    for (int i = 0; i < bitCount; i++) {
        putchar(bits[i] != 0 ? '1' : '0');
    }
    putchar('\n');
}

void onRow(const uint8_t* bits, int bitCount, void* context) {
    ReplayState* state = (ReplayState*)context;
    if (bitCount < 64) {
        state->shortRows++;
        return;
    }
    state->rows++;
    printf("row %d: %d bits\n", state->rows, bitCount);
    printf("  ");
    printBits(bits, bitCount);

    TpmsFrame frame;
    if (!tpmsDecodeFrame(bits, bitCount, frame)) {
        printf("  frame: none\n");
        return;
    }
    state->frames++;
    printf("  frame: protocol=%s id=%s pressureKpa=%.2f tempC=%.1f",
           frame.protocol, frame.id, frame.pressureKpa, frame.tempC);
    if (frame.hasBatteryOk) {
        printf(" batteryOk=%s", frame.batteryOk ? "true" : "false");
    }
    putchar('\n');
}

void trimLine(char* line) {
    size_t length = strlen(line);
    while (length > 0 && (line[length - 1] == '\n' || line[length - 1] == '\r' ||
                          line[length - 1] == ' ' || line[length - 1] == '\t')) {
        line[--length] = '\0';
    }
    char* start = line;
    while (*start == ' ' || *start == '\t') {
        start++;
    }
    if (start != line) {
        memmove(line, start, strlen(start) + 1);
    }
}

bool parseEdgeLine(const char* line, uint32_t* timeUs, uint8_t* level) {
    if (line[0] != 'E' || (line[1] != ' ' && line[1] != '\t')) {
        return false;
    }
    const char* p = line + 1;
    while (*p == ' ' || *p == '\t') {
        p++;
    }
    char* end = nullptr;
    errno = 0;
    unsigned long timeValue = strtoul(p, &end, 10);
    if (end == p || errno != 0 || timeValue > 0xFFFFFFFFUL) {
        return false;
    }
    p = end;
    while (*p == ' ' || *p == '\t') {
        p++;
    }
    errno = 0;
    unsigned long levelValue = strtoul(p, &end, 10);
    if (end == p || errno != 0 || (levelValue != 0 && levelValue != 1)) {
        return false;
    }
    p = end;
    while (*p == ' ' || *p == '\t') {
        p++;
    }
    if (*p != '\0') {
        return false;
    }
    *timeUs = (uint32_t)timeValue;
    *level = (uint8_t)levelValue;
    return true;
}

}  // namespace

int main(int argc, char** argv) {
    if (argc > 2) {
        fprintf(stderr, "Usage: %s <capture-file | ->\n", argv[0]);
        return 2;
    }
    FILE* input = stdin;
    if (argc == 2 && strcmp(argv[1], "-") != 0) {
        input = fopen(argv[1], "r");
        if (input == nullptr) {
            fprintf(stderr, "Cannot open %s\n", argv[1]);
            return 1;
        }
    }

    ReplayState state;
    ManchesterSlicer slicer;
    slicer.begin(onRow, &state);

    bool haveLastEdge = false;
    uint32_t lastEdgeUs = 0;
    long edgeCount = 0;

    bool haveBlock = false;
    int blockExpected = 0;
    int blockParsed = 0;
    int blockOverflow = 0;
    int blockDropped = 0;

    auto flushIdle = [&]() {
        if (!haveLastEdge) {
            return;
        }
        uint32_t idleUs = lastEdgeUs + ManchesterSlicer::kIdleTimeoutUs + 1;
        slicer.processIdle(idleUs);
        haveLastEdge = false;
    };

    auto finishBlock = [&](bool sawEnd) {
        if (!haveBlock) {
            return;
        }
        if (!sawEnd) {
            printf("# note: capture block has no #EDGE_END line\n");
        }
        if (blockOverflow != 0) {
            printf("# note: capture block overflowed on the board (truncated)\n");
        }
        if (blockDropped != 0) {
            printf("# note: capture block lost %d edges in the interrupt buffer\n",
                   blockDropped);
        }
        if (blockParsed != blockExpected) {
            printf("# note: capture block header says %d edges, read %d\n",
                   blockExpected, blockParsed);
        }
        haveBlock = false;
    };

    char line[1024];
    while (fgets(line, sizeof(line), input) != nullptr) {
        trimLine(line);
        if (line[0] == '\0') {
            continue;
        }
        if (strcmp(line, "#EDGE_END") == 0) {
            flushIdle();
            finishBlock(true);
            continue;
        }
        if (strncmp(line, "#EDGE_BEGIN", 11) == 0) {
            flushIdle();
            finishBlock(false);
            blockExpected = 0;
            blockParsed = 0;
            blockOverflow = 0;
            blockDropped = 0;
            haveBlock = true;
            // dropped= is optional so older capture logs still work.
            if (sscanf(line, "#EDGE_BEGIN count=%d overflow=%d dropped=%d",
                       &blockExpected, &blockOverflow, &blockDropped) < 2) {
                printf("# note: cannot read #EDGE_BEGIN line\n");
                blockExpected = 0;
                blockOverflow = 0;
                blockDropped = 0;
            }
            continue;
        }

        uint32_t edgeUs;
        uint8_t edgeLevel;
        if (!parseEdgeLine(line, &edgeUs, &edgeLevel)) {
            // Ignore comments, JSON sensor lines, and other text.
            continue;
        }
        if (haveLastEdge &&
            (uint32_t)(edgeUs - lastEdgeUs) > ManchesterSlicer::kIdleTimeoutUs) {
            flushIdle();
        }
        slicer.addEdge(edgeUs, edgeLevel);
        lastEdgeUs = edgeUs;
        haveLastEdge = true;
        edgeCount++;
        if (haveBlock) {
            blockParsed++;
        }
    }

    flushIdle();
    finishBlock(false);

    printf("# edges: %ld, rows: %d, short rows ignored: %d, frames: %d\n",
           edgeCount, state.rows, state.shortRows, state.frames);

    if (input != stdin) {
        fclose(input);
    }
    return 0;
}
