#!/bin/bash
. tools/emulator/lib.sh
exec > >(tee -a out/try.txt) 2>&1
setup; pic 00-app
adb shell input keyevent 3; sleep 1
demo --es do song; demo --es do notes; sleep 2
note "before switching on: pull opens the phone's own"; pull; ours; focus; pic 01-phone-own; adb shell cmd statusbar collapse; sleep 1
demo --es do on; sleep 5; demo --es do state
adb shell settings get secure enabled_accessibility_services
adb shell dumpsys accessibility | grep -i -A3 "bound services\|Spicy" | head -12
note "half pulled"
adb shell input motionevent DOWN 800 30; for y in 90 160 230 300 380 460; do adb shell input motionevent MOVE 800 $y; done; pic 02-half; adb shell input motionevent MOVE 800 1200; adb shell input motionevent UP 800 1200; sleep 2
ours; focus; pic 03-glass
sw 540 1900 540 700 300; sleep 1.5; pic 04-glass-notes
sw 540 1900 540 500 300; sleep 1.5; pic 05-glass-end
closeit; ours
for s in MaterialYou Spicy Frost Midnight; do demo --es do set --es shadeStyle $s; sleep 1; pull 800 260 3; pic 1-$s; closeit; done
adb shell cmd uimode night no; sleep 2
for s in LiquidGlass MaterialYou Spicy Frost Midnight; do demo --es do set --es shadeStyle $s; sleep 1; pull 800 260 3; pic 2-$s-light; closeit; done
adb shell cmd uimode night yes; sleep 2
demo --es do set --es shadeStyle LiquidGlass --es shadePlayerSize Stage; sleep 1; pull 800 260 3; pic 30-stage; closeit
demo --es do set --es shadePlayerSize Compact --es shadeLayout Split; sleep 1; pull 200 260 3; pic 31-split-notes; closeit; pull 900 260 3; pic 32-split-controls; closeit
demo --es do set --es shadePlayerSize Lyrics --es shadeLayout Together; sleep 1
note "phone's shade opened another way (home screen swipe, then by command)"
sw 540 1100 540 1800 180; sleep 2.5; ours; focus; pic 40-home-swipe; closeit
adb shell cmd statusbar expand-notifications; sleep 2.5; ours; focus; pic 41-expand; closeit
note "speed by style, small screen (this phone draws with the processor)"
small
for s in LiquidGlass MaterialYou Midnight; do demo --es do set --es shadeStyle $s; sleep 1; pull; closeit
adb shell dumpsys gfxinfo $P reset > /dev/null; for i in 1 2 3 4; do pull 800 160 1; adb shell input keyevent 4; sleep 0.6; done; echo "$s pulls: $(frames)"
pull; adb shell dumpsys gfxinfo $P reset > /dev/null; sleep 4; echo "$s resting open: $(frames)"; closeit; done
note "Android's own shade, for comparison"; demo --es do off; sleep 2; adb shell dumpsys gfxinfo com.android.systemui reset > /dev/null; for i in 1 2 3 4; do pull 800 160 1; adb shell cmd statusbar collapse; sleep 0.6; done; P0=$P; P=com.android.systemui; echo "system: $(frames)"; P=$P0; demo --es do on; sleep 4
note "lock screen keeps the phone's own (with a PIN)"
closeit; ours; adb shell locksettings set-pin 1234; adb shell svc power stayon false; adb shell input keyevent 26; sleep 2; adb shell input keyevent 26; sleep 2
adb shell dumpsys window | grep -m2 -i "keyguardshowing\|isKeyguardShowing\|mKeyguardShowing"
pull 800; ours; focus; pic 42-lock; adb shell cmd statusbar collapse; adb shell locksettings clear --old 1234; adb shell wm dismiss-keyguard; sleep 3; adb shell svc power stayon true
pull; ours; closeit
note "cost while closed: CPU ticks over 30 s, music playing in the made-up session"
sleep 121
pid=$(adb shell pidof $P | tr -d '\r'); a=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}'); sleep 30; b=$(adb shell cat /proc/$pid/stat | awk '{print $14+$15}'); echo "ticks (10 ms each) in 30 s: $((b-a))"
adb shell dumpsys meminfo $P | grep -E "TOTAL PSS|Graphics:" 
note "off brings the phone's own back"
demo --es do off; sleep 2; demo --es do state; pull; ours; focus; pic 43-off; adb shell cmd statusbar collapse; sleep 1
demo --es do on; sleep 4; pull; ours; closeit
note "crash once: comes back; twice: stays off"
demo --es do crash; sleep 1; pull; ours; focus; adb shell cmd statusbar collapse; sleep 8; demo --es do state; sleep 2
pull; ours; closeit
demo --es do crash; sleep 9; demo --es do state; sleep 2; pull; ours; focus; pic 44-after-crashes; adb shell cmd statusbar collapse
adb shell cmd package list packages $P
logs logcat
