#!/bin/bash
. tools/emulator/lib.sh
exec > >(tee -a out/duo.txt) 2>&1
sh1() { adb shell "$*" 2>/dev/null | tr -d '\r' | tail -1; }
adb_long() { $ANDROID_HOME/platform-tools/adb "$@"; }
fake() { adb shell pkill -f FakeShizuku; sleep 0.5; local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); (adb_long shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.FakeShizuku $*" >> out/fake.txt 2>&1 &); sleep 3; }
state() { note "$1: $(ours) $(adb logcat -d | grep -c 'FATAL EXCEPTION') crashes"; }
set() { demo --es do set "$@"; sleep 1.2; }
has() { nodes | grep -c -- "$1"; }
which() { local n="$(nodes)"; echo "notifications=$(grep -c '|Notifications$' <<< "$n") controls=$(grep -c 'Edit the controls' <<< "$n") one=$(grep -c 'Edit the tiles' <<< "$n")"; }
reset_frames() { adb shell dumpsys gfxinfo $P reset > /dev/null; }
setup; adb shell input keyevent 3; sleep 1
demo --es do song; demo --es do on; sleep 5
adb shell settings get secure navigation_mode; adb shell dumpsys window windows | grep -E "Window #|touchable region|mTouchableInsets" | cut -c1-140 | head -40
try() { note "$1"; adb logcat -c; pull 540 260 4; note "before $(ours)"; adb shell dumpsys input | grep -E "name='|touchableRegion" | cut -c1-200 | head -24; sw 540 2415 540 1200 ${2:-300}; sleep 3; note "$1: $(ours)"; adb logcat -d | grep -E "HomeWay|FATAL|ilfer|closeSystem|CLOSE_SYS|TouchInteraction|InputDispatcher" | cut -c1-240 | tail -25; pic "$3"; closeit; sleep 1; }
try "one, over home, 300 ms" 300 w1
try "one, over home, slow" 1200 w2
adb shell am start -a android.settings.SETTINGS; sleep 5
try "one, over an app, 300 ms" 300 w3
adb shell dumpsys activity activities | grep -m1 -i "topResumed"
set --ez shadeDuo true
adb shell am start -a android.settings.SETTINGS; sleep 5
try "two, over an app, 300 ms" 300 w4
adb shell input keyevent 3; sleep 2
try "two, over home, 300 ms" 300 w5
note "home key"; pull 540 260 4; adb shell input keyevent 3; sleep 3; note "home key: $(ours)"
