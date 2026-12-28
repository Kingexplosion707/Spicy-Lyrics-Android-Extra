#!/bin/bash
export PATH=$PATH:$ANDROID_HOME/platform-tools
A=$(which adb); adb() { timeout ${T:-40} $A "$@"; }
P=com.behnoud.spicylyrics.debug
APK=$PWD/app/build/outputs/apk/debug/app-debug.apk
mkdir -p out; cd out
exec > log.txt 2>&1
b() { adb shell am broadcast -n $P/com.tx24.spicyplayer.EdgeProbe "$@" > /dev/null; }
shot() { adb exec-out screencap -p > $1.png; }
cpu() { pid=$(adb shell pidof $P); a=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}'); ( sleep 4; adb shell top -b -H -n 1 -d 8 -p $pid | grep -E "RenderThread|spicylyrics|Lyrics" | head -5 ) & sleep 16; c=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}'); echo "[$1] cpu ticks (10 ms) in 16 s: $((c-a))"; }
film() { adb shell screenrecord --time-limit 9 --bit-rate 16000000 /sdcard/$1.mp4; adb pull /sdcard/$1.mp4 $1.mp4 > /dev/null; }
which ffmpeg || { sudo apt-get update -qq; sudo apt-get install -y -qq ffmpeg > /dev/null; }
T=120 adb install -r -g $APK
adb shell appops set $P SYSTEM_ALERT_WINDOW allow
adb shell pm grant $P android.permission.WRITE_SECURE_SETTINGS
adb shell cmd notification allow_listener $P/com.tx24.spicyplayer.playback.SessionAccessService
adb shell cmd overlay enable com.android.internal.display.cutout.emulation.hole; sleep 4
adb logcat -c
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell input keyevent 82; adb shell wm dismiss-keyguard
adb shell am start -n $P/com.tx24.spicyplayer.MainActivity; sleep 8
b --es do bar --ez overlayLyrics true --es overlayStyle StatusBar --ez overlayHideClock true --ez overlayStatusBarHideClock true
adb shell am start -n com.google.android.deskclock/com.android.deskclock.DeskClock; sleep 3
b --es do play; sleep 5
adb shell dumpsys activity services $P | grep -E 'ServiceRecord|isForeground'
adb shell dumpsys display | grep -o 'DisplayCutout{[^}]*}' | head -2
shot first; film spring
cpu "word effects 100%"
b --ei overlayBarWords 0; sleep 1; cpu "word effects off"
b --ei overlayBarWords 200; sleep 1; film strong; cpu "word effects 200%"
b --ei overlayBarWords 100 --es rendererStyle Bloom; sleep 1; film bloom; cpu "Bloom"
b --es rendererStyle Spring --es overlayColor Pink; sleep 2; film colour
b --es do pause; sleep 1; cpu "paused"
adb shell am start -n $P/com.tx24.spicyplayer.MainActivity; sleep 3; shot app
for f in spring strong bloom colour; do ffmpeg -loglevel error -y -i $f.mp4 -vf "crop=iw:200:0:0,fps=10,tile=1x24" -frames:v 3 $f-%d.png; done
echo "== crashes"; adb logcat -d | grep -E "FATAL|AndroidRuntime|ANR in" | head -40
