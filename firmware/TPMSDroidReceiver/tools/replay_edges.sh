#!/bin/sh
# Build and run the host edge replay tool.
# Usage: tools/replay_edges.sh <capture-file | ->
# Needs g++ on the host. Does not need a board or PlatformIO.
set -e
script_dir="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
root_dir="$(dirname "$script_dir")"
tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT

g++ -std=c++11 -O2 -Wall -Wextra \
    -I "$root_dir/src" \
    "$script_dir/replay_edges.cpp" \
    "$root_dir/src/tpms_frame_decode.cpp" \
    "$root_dir/src/tpms_manchester_slicer.cpp" \
    -o "$tmp_dir/replay_edges"
"$tmp_dir/replay_edges" "$@"
