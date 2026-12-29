#!/bin/bash
. tools/emulator/lib.sh
exec > >(tee -a out/looks.txt) 2>&1
setup; adb shell input keyevent 3; sleep 1
demo --es do song; demo --es do notes; sleep 2; demo --es do on; sleep 5
state() { note "$1: $(ours) $(adb logcat -d | grep -c 'FATAL EXCEPTION') crashes"; }
note "== the settings pages"
for p in Shade ShadeLooks ShadeLook ShadeLayout ShadeTop ShadeTiles ShadePlayer ShadeNotes ShadeGestures; do demo --es do page --es page $p; sleep 3.5; pic s-$p; sw 540 1900 540 500 300; sleep 1.2; pic s-$p-2; done; state settings
adb shell input keyevent 3; sleep 2
note "== ready-made looks"
for i in 0 1 2 3 4 5 6; do demo --es do ready --ei n $i; sleep 1.5; pull 800 260 3; pic r$i; state "look $i"; closeit; done
demo --es do ready --ei n 0
set() { demo --es do set "$@"; sleep 1.2; }
note "== round trip as text"; demo --es do round; sleep 1; adb logcat -d -s Demo | grep round | tail -1 | cut -c1-300
note "== choices"
set --ez shadeSeconds true --ez shadeClockCentre true --es shadeLine "Make today count" --es shadeSliders "Brightness,Media,Ring,Alarm" --ez shadeSliderPercent true --ei shadeTileRows 2; pull 800 260 3; pic c1; state c1; tap "more" 50 1.5 || tap "tiles" 50 1.5; pic c1b; closeit
set --ez shadePrivate true --es shadeQuietNotes Folded --ez shadeNoteTint true --es shadeNoteDensity Compact --es shadeParts "Notes:1,Player:0,Tiles:0,Sliders:0"; demo --es do set --es shadeParts "Notes,-Player,-Tiles,-Sliders"; sleep 1; demo --es do notes; pull 800 260 3; pic c2; nodes | head -30; tap "Tap to show" 50 1.5; pic c2b; tap "quiet" 50 1.5; pic c2c; closeit
set --ez shadePrivate false --es shadeSwipeLeft Snooze --es shadeSwipeRight Nothing; pull 800 260 2.5; y=$(nodes | grep -m1 "Course schedule" | cut -d'|' -f2); sw 200 $((y*100/Z)) 900 $((y*100/Z)) 100; sleep 1.5; note "right does nothing: $(nodes | grep -c "Course schedule")"; sw 900 $((y*100/Z)) 200 $((y*100/Z)) 100; sleep 1.5; note "left snoozes: $(nodes | grep -c "Course schedule") $(nodes | grep -i snooz | head -1)"; closeit
note "== closing by itself, after a tile, by a tap beside it"
demo --es do reset; sleep 1; set --ei shadeAutoClose 5; pull; note "just open $(ours)"; sleep 6; note "six seconds on $(ours)"; set --ei shadeAutoClose 0 --ez shadeCloseTile true --es shadeTiles "Timer:S,AutoRotate:W"; pull; tap "Auto-rotate" 50 2; note "after a tile $(ours)"; set --ez shadeCloseTile false --ei shadeDrop 200; pull; adb shell input tap $((540*Z/100)) $((90*Z/100)); sleep 1.5; note "tapped beside it $(ours)"; closeit 
demo --es do reset; sleep 1
for m in Zoom Rise; do set --es shadeMotion $m; adb shell input motionevent DOWN 800 30; for y in 90 200 330 460 600; do adb shell input motionevent MOVE 800 $y; done; pic m-$m; adb shell input motionevent UP 800 600; sleep 1; closeit; done
set --ei shadePull 60; pull; ours; closeit; set --ei shadePull 160 --ei shadeSpeed 200 --ei shadeBounce 200; pull; ours; closeit; set --ei shadeSpeed 50 --ei shadeBounce 0; pull 800 260 3; ours; closeit
demo --es do reset; sleep 1; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 3; set --ez shadeSwapped true; sw 1500 20 1500 900 260; sleep 3; pic w1; closeit; set --ez shadeWide false; sw 1500 20 1500 900 260; sleep 3; pic w2; closeit; adb shell settings put system user_rotation 0; sleep 2; demo --es do reset
note "== every ready-made look against the one it came with, small screen"
small
for i in 0 1 2 3 4 5 6 0; do demo --es do ready --ei n $i; sleep 1; pull; closeit; adb shell dumpsys gfxinfo $P reset > /dev/null; for k in 1 2 3; do pull 800 160 1; adb shell input keyevent 4; sleep 0.6; done; echo "look $i pulls: $(frames)"; pull; adb shell dumpsys gfxinfo $P reset > /dev/null; sleep 4; echo "look $i resting open: $(frames)"; closeit; done
logs looks-log; adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
