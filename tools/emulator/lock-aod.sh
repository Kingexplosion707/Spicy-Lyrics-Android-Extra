#!/bin/bash
# The lock screen panel on a phone with a PIN: waking, unlocking, always-on displays, and what comes over it.
. tools/emulator/lib.sh
exec > >(tee -a out/lock.txt) 2>&1
adb logcat -G 16M
who() { adb shell dumpsys window windows | awk '/Window #/{w=$0} /mHasSurface=true/{if (w ~ /Spicy Lyrics lock screen/) f=1} END{printf f?"PANEL_THERE ":"no_panel "}'; adb shell dumpsys window | grep -m1 mCurrentFocus | tr -d '\r'; }
lk() { adb logcat -d -v time -s LockLog:I | tail -${1:-1} | cut -c1-260; }
ok() { note "$1 | $(who) | $(lk)"; pic "$2"; }
power() { adb shell input keyevent 26; sleep ${1:-2}; }
dt() { adb shell input tap 324 1000; }
locked() { adb shell dumpsys window policy 2>/dev/null | grep -m1 -E "mIsShowing|showing=" | tr -d '\r '; }
rec() { adb emu screenrecord start --fps 30 --size 432x960 --time-limit 60 $PWD/out/$1.webm > /dev/null; sleep 1; }
cut_() { adb emu screenrecord stop > /dev/null; sleep 2; ffmpeg -loglevel error -y -i out/$1.webm -vf "fps=15,mpdecimate=hi=200:lo=100:frac=0.05,scale=150:-1,tile=14x4" -frames:v 1 -vsync 0 out/$1-sheet.png; ls -la out/$1* ; rm -f out/$1.webm; }
setup; small
adb shell svc power stayon true; adb shell settings put system screen_off_timeout 600000
adb shell locksettings set-pin 1234; adb shell settings put secure lock_screen_lock_after_timeout 0
adb shell input keyevent 3; sleep 1; demo --es do song; demo --es do notes; sleep 1
[ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 36 ] && demo --es do set --es lockPanelBack Colours; demo --es do lockon; sleep 6; demo --es do lockstate
note "7 this app's always-on display"
demo --es do aod --ez on true; sleep 2; adb logcat -c; rec aod; power 6; pic 30-aod; note "always-on: $(who) $(lk 4)"
dt; sleep 3; ok "tapped away" 31-from-aod; cut_ aod
power 6; ok "always-on again" 32-aod2; power 3; ok "off for real" 33-off; power 3; ok "woken" 34-woken
adb shell svc power stayon false; adb shell settings put system screen_off_timeout 5000; sleep 14; ok "timed out to always-on" 35-timeout; adb shell settings put system screen_off_timeout 600000
dt; sleep 3; sw 540 2270 540 1300 180; sleep 2.5; adb shell input text 1234; adb shell input keyevent 66; sleep 3; ok "unlocked out of it" 36-unlocked
demo --es do aod --ez on false; sleep 1
adb logcat -d | grep -E "Keyguard|Biometric|Bouncer|UnlockActivity" | tail -500 | cut -c1-260 > out/sysui.txt; # 
logs lock-log; adb logcat -d -v time -s LockLog:I > out/locklog.txt
