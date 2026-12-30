#!/bin/bash
# A tap on the status bar, alone and with a pull behind it.
. tools/emulator/lib.sh
exec > >(tee -a out/tapthen.txt) 2>&1
adb_long() { $ANDROID_HOME/platform-tools/adb "$@"; }
fake() { adb shell pkill -f FakeShizuku; sleep 0.5; local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); (adb_long shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.FakeShizuku $*" >> out/fake.txt 2>&1 &); sleep 4; }
seen() { adb shell logcat -b events -d | grep -c notification_panel_revealed; }
strip() { adb shell dumpsys window windows | tr -d '\r' | awk '/Window #/{f=($0 ~ /Spicy Lyrics status bar/)} f&&/fl=/{print; exit}' | grep -q NOT_TOUCHABLE && echo "strip off" || echo "strip on"; }
top() { adb shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus | sed 's/.* u0 //;s/}.*//' | cut -c1-50; }
app() { adb shell am start -a android.settings.SETTINGS > /dev/null; sleep 2; }
setup; fake; demo --es do on; sleep 5; app; sleep 2
for i in 1 2 3 4; do app; adb shell logcat -b events -c; adb shell input tap 700 40; sleep 0.3; a=$(strip); sleep 1.5; note "tap alone $i: $a, then $(strip), $(ours), the phone's own $(seen), $(top)"; done
for k in 1 2 3; do for gap in 0 0.05 0.15 0.3 0.6; do app; b="$(strip)"; adb shell logcat -b events -c; adb shell "input tap 700 40; sleep $gap; input swipe 700 20 720 1400 90"; sleep 1.5; note "gap $gap: before $b, $(ours), the phone's own $(seen), $(strip), $(top)"; closeit; sleep 0.5; done; done
for i in 1 2 3 4; do app; adb shell logcat -b events -c; sw 700 20 720 1400 90; sleep 1.5; note "no tap $i: $(ours), the phone's own $(seen)"; closeit; sleep 0.5; done
