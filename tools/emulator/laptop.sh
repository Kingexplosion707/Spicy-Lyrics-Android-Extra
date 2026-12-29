#!/bin/bash
export PATH=$PATH:$ANDROID_HOME/platform-tools
A=$(which adb); adb() { timeout ${T:-40} $A "$@"; }
P=com.behnoud.spicylyrics.debug
APK=$PWD/app/build/outputs/apk/debug/app-debug.apk
mkdir -p out; export OUT=$PWD/out
exec > out/log.txt 2>&1
b() { adb shell am broadcast -n $P/com.tx24.spicyplayer.LaptopProbe "$@" > /dev/null; }
shot() { adb exec-out screencap -p > $OUT/$1.png; echo "$(date +%T.%N | cut -c1-12) shot $1"; }
tap() { for i in 1 2 3 4 5 6; do adb shell uiautomator dump /sdcard/d.xml > /dev/null; adb shell cat /sdcard/d.xml > d.xml
  xy=$(python3 -I -c "import re;s=open('d.xml').read();m=re.search(r'(?:text|content-desc)=\"$1\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',s);print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else None")
  [ -n "$xy" ] && { echo "tap $1 at $xy"; adb shell input tap $xy; return; }; sleep 1; done; echo "NOT FOUND: $1"; grep -o 'text="[^"]*"' d.xml | sort -u | head -40; }
T=120 adb install -r -g $APK
adb shell appops set $P SYSTEM_ALERT_WINDOW allow
adb emu redir add udp:47873:47873; adb emu redir list
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell svc wifi enable; adb shell svc power stayon false; adb shell settings put system screen_off_timeout 600000
adb shell input keyevent 82; adb shell wm dismiss-keyguard; adb logcat -c
b --es edgeStyle Fade --es edgeColor Rainbow --ei edgeThickness 8
FAKE_LAPTOP=${1:-150} FAKE_LAPTOP_LOG=$OUT/laptop.txt ./gradlew --no-daemon :core:test --tests '*FakeLaptop' --rerun > $OUT/gradle.txt 2>&1 &
adb shell am start -n $P/com.tx24.spicyplayer.ProbeActivity; sleep 4; shot 1-phone-only
tap "This phone"; sleep 1; shot 2-menu; tap "Spotifast on the laptop"; sleep 2; shot 3-unpaired
until [ -f $OUT/laptop.txt ] || grep -q "FAILED" $OUT/gradle.txt; do sleep 1; pgrep -f gradlew > /dev/null || pgrep -f GradleWrapperMain > /dev/null || break; done
tap "Pair"; sleep 3; shot 4-looking; tap "TEST-LAPTOP"; sleep 2; shot 5-compare; tap "Yes, the same"; sleep 6; shot 6-paired; adb shell screencap -p /dev/null; tap "OK"; sleep 1; shot 7-connected
adb shell dumpsys wifi | grep -iE "spicy" | head -8
b --es do sync --ez edgeEverywhere true
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME; sleep 3
for i in 1 2 3 4 5 6 7 8; do shot home-$i; sleep 3; done
adb shell input keyevent 26; echo "$(date +%T) screen off"; sleep 8; adb shell dumpsys wifi | grep -iE "spicy" | head -8
adb shell input keyevent 26; sleep 0.5; adb shell wm dismiss-keyguard; echo "$(date +%T) screen on"; sleep 4
for i in 1 2 3 4 5 6; do shot back-$i; sleep 2; done
pid=$(adb shell pidof $P); a=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}'); sleep 10; c=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}'); echo "cpu ticks (10 ms) in 10 s: $((c-a))"
wait; echo "$(date +%T) the laptop is off"; sleep 6; shot off
adb logcat -d -s Probe LaptopSound | tail -80
echo "== crashes"; adb logcat -d | grep -E "FATAL|AndroidRuntime|ANR in|StrictMode" | grep -v "Shutting\|START\|uiautomator" | head -40
