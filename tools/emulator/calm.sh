#!/bin/bash
# Nothing switched at all: how often this phone's own panel misses by itself.
NAME=calm; . tools/emulator/toggle-lib.sh
for i in $(seq 1 14); do try "nothing switched $i"; done
