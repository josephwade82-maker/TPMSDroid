#!/bin/sh
# Build and run the host tests for the 315 MHz decoder.
# Needs g++ on the host. Does not need a board or PlatformIO.
set -e
cd "$(dirname "$0")"
tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT

for test_name in test_frame_decode test_manchester_slicer test_link_text; do
    g++ -std=c++11 -Wall -Wextra -I ../src "$test_name.cpp" \
        ../src/tpms_frame_decode.cpp ../src/tpms_manchester_slicer.cpp \
        ../src/tpms_link_text.cpp \
        -o "$tmp_dir/$test_name"
    "$tmp_dir/$test_name"
done

# Check the replay tool with the example capture fixtures.
../tools/replay_edges.sh fixtures/eg53ma4_120.edges.txt > "$tmp_dir/eg_replay.txt"
grep -q "row 1: 120 bits" "$tmp_dir/eg_replay.txt"
grep -q "frame: protocol=Schrader-EG53MA4 id=73A29134 pressureKpa=2.75 tempC=23.0" "$tmp_dir/eg_replay.txt"

../tools/replay_edges.sh fixtures/gm_aftermarket_130.edges.txt > "$tmp_dir/gm_replay.txt"
grep -q "row 1: 130 bits" "$tmp_dir/gm_replay.txt"
grep -q "frame: protocol=GM-Aftermarket id=0078491766 pressureKpa=0.00 tempC=23.0 batteryOk=true" "$tmp_dir/gm_replay.txt"

# Mixed log on standard input: JSON lines between two capture blocks.
{
    echo '{"type":"sensor","id":"A1B2C3D4"}'
    cat fixtures/eg53ma4_120.edges.txt
    echo '{"type":"sensor","id":"9C1E0B62"}'
    cat fixtures/gm_aftermarket_130.edges.txt
} > "$tmp_dir/mixed.txt"
../tools/replay_edges.sh - < "$tmp_dir/mixed.txt" > "$tmp_dir/mixed_replay.txt"
grep -q "row 1: 120 bits" "$tmp_dir/mixed_replay.txt"
grep -q "row 2: 130 bits" "$tmp_dir/mixed_replay.txt"
grep -q "id=73A29134" "$tmp_dir/mixed_replay.txt"
grep -q "id=0078491766" "$tmp_dir/mixed_replay.txt"
grep -q "# edges: 426, rows: 2, short rows ignored: 0, frames: 2" "$tmp_dir/mixed_replay.txt"

# A truncated block with no end line must give notes, not fail.
# It also keeps the older header without dropped=.
printf '#EDGE_BEGIN count=1 overflow=1\nE 0 0\n' > "$tmp_dir/truncated.txt"
../tools/replay_edges.sh "$tmp_dir/truncated.txt" > "$tmp_dir/truncated_out.txt"
grep -q "capture block overflowed" "$tmp_dir/truncated_out.txt"
grep -q "capture block has no #EDGE_END line" "$tmp_dir/truncated_out.txt"

# Lost edges in the interrupt ring buffer must give a note.
printf '#EDGE_BEGIN count=1 overflow=0 dropped=3\nE 0 0\n#EDGE_END\n' > "$tmp_dir/dropped.txt"
../tools/replay_edges.sh "$tmp_dir/dropped.txt" > "$tmp_dir/dropped_out.txt"
grep -q "capture block lost 3 edges in the interrupt buffer" "$tmp_dir/dropped_out.txt"

printf "replay_edges: fixtures passed\n"
