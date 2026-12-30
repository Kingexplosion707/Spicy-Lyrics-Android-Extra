#!/bin/bash
# The lock screen panel on a phone with a PIN: waking, unlocking, always-on displays, and what comes over it.
. tools/emulator/lib.sh
exec > >(tee -a out/lock.txt) 2>&1
adb logcat -G 16M
who() { adb shell dumpsys window windows | awk '/Window #/{w=$0} /mHasSurface=true/{if (w ~ /Spicy Lyrics lock screen/) f=1} END{printf f?"PANEL_THERE ":"no_panel "}'; adb shell dumpsys window | grep -m1 mCurrentFocus | tr -d '\r'; }
lk() { adb logcat -d -v time -s LockLog:I | tail -${1:-1} | cut -c1-260; }
ok() { note "$1 | $(who) | $(lk)"; pic "$2"; }
power() { adb shell input keyevent 26; sleep ${1:-2}; }
dt() { adb shell input tap 324 620; }
locked() { adb shell dumpsys window policy 2>/dev/null | grep -m1 -E "mIsShowing|showing=" | tr -d '\r '; }
rec() { adb emu screenrecord start --fps 30 --size 432x960 --time-limit 60 $PWD/out/$1.webm > /dev/null; sleep 1; }
cut_() { adb emu screenrecord stop > /dev/null; sleep 2; ffmpeg -loglevel error -y -i out/$1.webm -vf "fps=15,mpdecimate=hi=200:lo=100:frac=0.05,scale=150:-1,tile=14x4" -frames:v 1 -vsync 0 out/$1-sheet.png; ls -la out/$1* ; rm -f out/$1.webm; }
setup; small
adb shell svc power stayon true; adb shell settings put system screen_off_timeout 600000
adb shell locksettings set-pin 1234; adb shell settings put secure lock_screen_lock_after_timeout 0
adb shell input keyevent 3; sleep 1; demo --es do song; demo --es do notes; sleep 1
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 36 ] && demo --es do set --es lockPanelBack Colours; demo --es do lockon; sleep 6; demo --es do lockstate
note "7 the change to this app's always-on display, by the clock"
F=$(fc-match -f '%{file}' mono)
demo --es do aod --ez on true; sleep 3
for n in 1 2 3; do
rec aod$n; T0=$(adb shell date +%s.%N | cut -c1-14)
(for k in $(seq 1 14); do adb shell 'date +%T.%N | cut -c1-12; dumpsys window windows | grep -A40 "Spicy Lyrics lock screen}" | grep -E "mAttrs|alpha|mHasSurface|shown=|isVisible|isOnScreen|mLastHidden|mDrawState" | head -8; dumpsys power | grep -m1 mWakefulness='; done > out/state$n.txt 2>&1) &
sleep 1; adb shell input keyevent 26; sleep 8; adb emu screenrecord stop > /dev/null; sleep 2; echo "recording $n from about $T0"
ffmpeg -loglevel error -y -i out/aod$n.webm -vf "fps=12,eq=gamma=1.8,drawtext=fontfile=$F:text='%{pts}':fontsize=60:fontcolor=red:box=1:boxcolor=white:x=10:y=400,scale=150:-1,tile=16x9" -frames:v 1 -vsync 0 out/aod$n-sheet.png; rm -f out/aod$n.webm; adb logcat -d -v time -s LockLog:I | cut -c7-170 > out/log$n.txt
[ "$REC" = 0 ] || rec tap$n; note "tapped"; dt; sleep 0.5; adb shell top -b -n 1 -H -m 12 > out/top$n.txt; sleep 8; [ "$REC" = 0 ] || { adb emu screenrecord stop > /dev/null; sleep 2; }; [ "$REC" = 0 ] || ffmpeg -loglevel error -y -i out/tap$n.webm -vf "fps=8,scale=150:-1,tile=16x6" -frames:v 1 -vsync 0 out/tap$n-sheet.png; rm -f out/tap$n.webm; pic after$n; note "9 s after the tap | $(lk)"; sw 540 2270 540 1300 180; sleep 6; adb shell input text 1234; adb shell input keyevent 66; sleep 5; adb shell input keyevent 3; sleep 2; pic home$n
done
logs lock-log
adb logcat -d -v time -s LockLog:I > out/locklog.txt
adb logcat -d -v time | grep -E "LockPanel|Choreographer|Davey|Slow |am_|ActivityManager.*spicylyrics|libprocessgroup|Zygote" | cut -c1-300 | tail -400 > out/stuck.txt
