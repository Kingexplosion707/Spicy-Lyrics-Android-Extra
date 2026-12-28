#!/bin/bash
# Uses the open panel by its labels: tiles, sheets, edit mode, player, notifications, replies, settings pages.
. tools/emulator/lib.sh
exec > >(tee -a out/touch.txt) 2>&1
setup; pic 50-app; small
adb shell input keyevent 3; sleep 1; demo --es do song; demo --es do notes; sleep 1
demo --es do on; sleep 5; demo --es do state
for k in 100 160 260 500; do pull 800 $k 1.5; echo "pull in $k ms: $(ours)"; closeit; done
pull; pic 51-open; note "everything it says"; nodes
note "player"; tap "Pause"; tap "Play"; tap "Next song"; tap "Like"; tap "Shuffle"
note "queue"; tap "Up next" ; pic 52-queue; closeit
note "tiles that need no Shizuku"
q() { echo "    $1: $(timeout 20 adb shell $2 | tr -d '\r' | head -c 80)"; }
q rotate "settings get system accelerometer_rotation"; tap "Auto-rotate"; q rotate "settings get system accelerometer_rotation"
q night "settings get secure night_display_activated"; tap "Night Light"; q night "settings get secure night_display_activated"
pic 53-tiles
note "sheets"; tap "Timer"; pic 54-timer; closeit; ours
tap "All volumes"; pic 55-volume; closeit
tap "Power"; pic 56-power; closeit; ours
note "sliders"; q bright "settings get system screen_brightness"; IFS='|' read -r x y size _ <<< "$(nodes | grep -m1 Brightness)"; adb shell input swipe $x $y $((x+140)) $y 300; sleep 1; q bright "settings get system screen_brightness"
note "edit mode"; tap "Edit the tiles"; pic 57-edit; sw 540 1900 540 700 400; sleep 1; pic 58-edit-store; closeit; ours
note "notifications"; sw 540 1900 540 600 400; sleep 1.2; pic 60-notes; nodes | tail -45
tap "Reply"; sleep 1; pic 61-reply; adb shell input text "On%smy%sway"; sleep 1.5; pic 62-typed; tap "Send"; sleep 1; pic 63-sent; ours
tap "Copy"; pic 64-copied
sw 300 1200 1050 1200 160; sleep 0.8; pic 65-swiped; tap "Undo"; pic 66-undo
closeit; ours
note "status bar gestures"
demo --es do set --es shadeBarSwipe Volume --es shadeBarDouble PlayPause; sleep 1
q media "cmd media_session volume --stream 3 --get"; sw 300 40 800 40 300; sleep 1; q media "cmd media_session volume --stream 3 --get"
adb shell "input tap 360 24; input tap 360 24"; sleep 1.5
note "sideways screen"; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 3; pull 1500 260; pic 67-landscape; ours; closeit; adb shell settings put system user_rotation 0; sleep 2
note "full screen app: the bar is hidden, the first swipe brings the bar"
adb shell cmd statusbar collapse
note "settings pages"
adb shell am start -W -n $P/com.tx24.spicyplayer.MainActivity | grep -i time; sleep 2; pull; tap "Control centre settings" 50 3; pic 70-settings; for i in 1 2 3; do sw 540 1900 540 700 400; sleep 1; done; pic 71-settings-end
logs touch-log
