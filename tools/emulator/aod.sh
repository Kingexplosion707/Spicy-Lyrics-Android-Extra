#!/bin/bash
export PATH=$PATH:$ANDROID_HOME/platform-tools
A=$(which adb); adb() { timeout ${T:-40} $A "$@"; }
P=com.behnoud.spicylyrics.debug
APK=$PWD/app/build/outputs/apk/debug/app-debug.apk
mkdir -p out; cd out
exec > aodlog.txt 2>&1
b() { adb shell am broadcast -n $P/com.tx24.spicyplayer.EdgeProbe "$@" > /dev/null; }
shot() { adb exec-out screencap -p > $1.png; }
note() { adb shell "cmd notification post -t '$2' $1 '$3'" > /dev/null; }
T=120 adb install -r -g $APK
adb shell cmd notification allow_listener $P/com.tx24.spicyplayer.playback.SessionAccessService
adb shell cmd overlay enable com.android.internal.display.cutout.emulation.hole; sleep 3
adb logcat -c
adb shell settings put secure immersive_mode_confirmations confirmed
b --ez overlayLyrics false --ez ambientAsAod true --ez aodNotifications true --ez aodControls true --es edgeStyle Bars --es edgeColor Rainbow --ez aodEdge true --ez edgeCameraRing true --ez aodAutoBrightness false --ei aodLevel 100 --ez aodHideInPocket false --ez aodHideFaceDown false
b --es do bar; b --es do play; sleep 2
adb shell am start -n $P/com.tx24.spicyplayer.aod.AlwaysOnActivity; sleep 5; shot aod-plain
note a "Maya" "Are we still on for Saturday?"; sleep 1.8; shot aod-unlocked
sleep 2.7; shot aod-late; sleep 1.4; shot aod-leaving; sleep 2; shot aod-after
note a "Maya" "Are we still on for Saturday?"; sleep 1.8; shot aod-repeat
note b "A very long title that goes on and on well past the width of the phone" "And a long message under it too, which has to end in dots somewhere before the edge of the pill"; sleep 1.8; shot aod-long; sleep 6
adb shell am start -n $P/com.tx24.spicyplayer.aod.AlwaysOnActivity --activity-clear-task; b --es aodStyle Player; adb shell input keyevent 3; sleep 1
adb shell locksettings set-pin 1234; adb shell input keyevent 26; sleep 2; adb shell input keyevent 26; sleep 2
adb shell am start -n $P/com.tx24.spicyplayer.aod.AlwaysOnActivity; sleep 5
note c "Bank" "Secret words"; sleep 1.8; shot aod-locked; sleep 6
b --ez edgeCameraRing false --ez aodEdge false; note d "Maya" "Second"; sleep 1.8; shot aod-locked-noedge
adb shell input keyevent 4; adb shell locksettings clear --old 1234
echo "== crashes"; adb logcat -d | grep -E "FATAL|AndroidRuntime|ANR in" | grep -v "Shutting\|START\|uiautomator" | head -30
