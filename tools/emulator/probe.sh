#!/bin/bash
. tools/emulator/lib.sh
exec > >(tee -a out/probe.txt) 2>&1
adb root; sleep 3; adb wait-for-device
for t in InputDispatcherOutboundEvent InputDispatcherInboundEvent InputDispatcherFocus InputDispatcherTouchMode; do adb shell setprop log.tag.$t DEBUG; done
setup; small
adb shell input keyevent 3; sleep 1; demo --es do song; demo --es do notes; sleep 1
demo --es do on; sleep 6
adb logcat -c; pull; ours; pic p1; adb logcat -d -v time > out/pull1.txt; adb shell dumpsys input > out/input.txt
closeit; sleep 1; adb logcat -c; pull 800 600; ours; pic p2; adb logcat -d -v time > out/pull2.txt
closeit; sleep 1; adb logcat -c; pull 800 600; ours; pic p3; adb logcat -d -v time > out/pull3.txt
