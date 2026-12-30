#!/bin/bash
# Pulled while it's switched off, then on again: does it come back?
NAME=pulled; . tools/emulator/toggle-lib.sh
for i in 1 2 3; do try "before $i"; done
for r in 1 2 3; do
flag statusbar-expansion; sleep 1; sw 700 20 700 1500 200; sleep 1; flag none; sleep 1; for i in 1 2; do try "round $r, pulled while off, $i"; done
done
adb shell input keyevent 26; sleep 2; adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2; try "after locking"
flag statusbar-expansion; sleep 1; sw 700 20 700 1500 200; sleep 1; flag none; sleep 1; try "again"; sleep 20; try "20 s later"
