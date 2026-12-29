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
setup; adb shell input keyevent 3; sleep 1; adb shell dumpsys battery unplug
demo --es do song; demo --es do notes; sleep 2; demo --es do on; sleep 5
note "== frames, the usual panel"; pull; closeit; sleep 1; reset_frames; for i in 1 2 3 4; do pull 800 260 0.8; closeit; done; frames
set --ez shadeDuo true
note "== left and right"; pull 200 260 3; note "left: $(which)"; pic n1; nodes | cut -c1-90 | head -40; state notes; closeit
pull 860 260 3; note "right: $(which)"; pic c1; nodes | cut -c1-90 | head -40; state controls
note "== frames, both panels"; closeit; reset_frames; for i in 1 2 3 4; do pull 860 260 0.8; closeit; done; note "controls $(frames)"; reset_frames; for i in 1 2 3 4; do pull 200 260 0.8; closeit; done; note "notifications $(frames)"
note "== pages"; pull 860 260 2; sw 540 1700 540 700 200; sleep 2.5; pic c2; note "music page: $(has 'Media volume') $(has 'Up next')"; sw 540 1500 540 600 200; sleep 2; pic c3; note "connections page: $(has 'Hotspot') $(has 'Data Saver')"; sw 540 1500 540 500 250; sleep 1.5; note "past the last page: $(ours)"
pull 860; sw 540 2385 540 1500 200; sleep 1.5; note "by the handle: $(ours)"; pull 200; sw 540 2385 540 1500 200; sleep 1.5; note "handle, notifications: $(ours)"
note "== sliders"; pull 860; b=$(sh1 settings get system screen_brightness); n=$(nodes | grep -m1 "|Brightness"); IFS='|' read -r x y _ <<< "$n"; adb shell input swipe $x $y $x $((y-120)) 300; sleep 1; note "brightness $b -> $(sh1 settings get system screen_brightness) ($n)"; v=$(adb shell dumpsys audio | grep -A8 "STREAM_MUSIC" | grep -m1 streamVolume); n=$(nodes | grep -m1 "|Media volume"); IFS='|' read -r x y _ <<< "$n"; adb shell input swipe $x $y $x $((y+100)) 300; sleep 1; note "volume $v -> $(adb shell dumpsys audio | grep -A8 "STREAM_MUSIC" | grep -m1 streamVolume)"; state sliders
note "== held"; tap "|Brightness" 700 1.5; pic h1; adb shell input tap 60 200; sleep 1; state "after a tap beside the sheet"; tap "|Connections" 700 1.5; pic h2
note "== switches through the shell"; fake; closeit; pull 860 260 4; tap "|Connections" 700 1.5; tap "|Hotspot" 50 5; note "hotspot $(adb shell dumpsys tethering | grep -c TetheredState) $(nodes | grep -m1 '|Hotspot') $(ours)"; tap "|Hotspot" 50 5; note "hotspot $(adb shell dumpsys tethering | grep -c TetheredState) $(nodes | grep -m1 '|Hotspot') $(ours)"; tap "|Wi-Fi" 50 4; note "wifi $(sh1 settings get global wifi_on) $(nodes | grep -m1 '|Wi-Fi') $(ours)"; tap "|Wi-Fi" 50 4; note "wifi $(sh1 settings get global wifi_on) $(ours)"; closeit; closeit
note "== moving them about"; adb shell input keyevent 3; sleep 2; pull 860 260 3; tap "Edit the controls" 50 1.5; pic e1; tap "Remove Timer" 50 1; tap "Resize Lyrics" 50 1; tap "Resize Music player" 50 1; n=$(nodes | grep -m1 "|Flashlight"); IFS='|' read -r x y _ <<< "$n"; adb shell input swipe $x $y $((x+260)) $y 900; sleep 1; pic e2; sw 540 1900 540 700 300; sleep 1.5; pic e3; tap "Done" 50 1.5; pic e4; state edited; adb shell run-as $P cat shared_prefs/ui.xml | grep -o 'shadeDuoTiles">[^<]*'; closeit; demo --es do unset --es key shadeDuoTiles; sleep 1
note "== notifications swiped away, and pushed up"; demo --es do many --ei n 4; sleep 1; pull 200 260 2.5; sw 540 1600 540 900 400; sleep 1.5; pic n2; y=$(nodes | grep -m1 "Chat 4" | cut -d'|' -f2); note "at $y"; adb shell input swipe 200 $y 900 $y 100; sleep 1.5; note "still shown $(has 'Chat 4') $(ours)"; pic n3; closeit
note "== the dividing line and the sides"; set --ei shadeDuoSplit 30; pull 440; note "40% with the line at 30: $(which)"; closeit; set --ez shadeSwapped true; pull 200; note "left, swapped: $(which)"; closeit; set --ez shadeSwapped false --ei shadeDuoSplit 50
note "== without the music behind"; set --ez shadeDuoNotesMusic false --ez shadeDuoControlsMusic false; pull 200 260 2.5; pic n4; closeit; pull 860 260 2.5; pic c4; closeit; adb shell cmd uimode night no; sleep 3; pull 860 260 2.5; pic c5; closeit; pull 200 260 2.5; pic n5; closeit; adb shell cmd uimode night yes; sleep 2; set --ez shadeDuoNotesMusic true --ez shadeDuoControlsMusic true
note "== one right after the other"; pull 200 260 2; adb shell input keyevent 4; sw 860 30 860 1500 200; sleep 2; note "right, while the left leaves: $(which)"; closeit; closeit; sleep 1; note "== half way"; for x in 200 860; do adb shell input motionevent DOWN $x 30; for y in 90 200 330 460 700 1100; do adb shell input motionevent MOVE $x $y; done; sleep 0.5; pic m-$x; adb shell input motionevent UP $x 1100; sleep 2; note "let go at $x: $(which)"; closeit; sleep 2; done
note "== sideways"; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; adb shell input swipe 400 20 400 900 260; sleep 3; pic w1; closeit; adb shell input swipe 1900 20 1900 900 260; sleep 3; pic w2; closeit; adb shell settings put system user_rotation 0; sleep 3
note "== settings"; demo --es do page --es page ShadeDuo; sleep 5; pic s1; sw 540 1900 540 500 300; sleep 1; pic s2; adb shell input keyevent 4; sleep 1; adb shell input keyevent 3; sleep 1; demo --es do page --es page Shade; sleep 4; pic s3
adb shell input keyevent 3; sleep 1; note "== back to one panel"; set --ez shadeDuo false; pull; note "$(which)"; pic one; closeit
logs duo-log; adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -60
