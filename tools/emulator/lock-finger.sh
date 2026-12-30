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
demo --es do set --es lockPanelBack Colours; demo --es do lockon; sleep 6; demo --es do lockstate
note "a fingerprint"
adb shell dumpsys fingerprint | head -12
txt() { timeout 25 adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -o 'text="[^"]\+"[^>]*bounds="[^"]*"' | sed -E 's/text="([^"]+)".*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]"/\2 \3 \4 \5 \1/'; }
press() { local l; l=$(echo "$T" | grep -m1 -iE " ($1)\$") || return 1; read -r a b c d t <<< "$l"; adb shell input tap $(((a+c)/2)) $(((b+d)/2)); echo "   pressed $t"; }
adb shell am start -a android.settings.FINGERPRINT_ENROLL > /dev/null; sleep 4
for i in $(seq 1 22); do T=$(txt); echo "-- $(echo "$T" | cut -d' ' -f5- | tr '\n' '|' | cut -c1-160)"; echo "$T" | grep -qi "re-enter\|enter your pin\|enter pin" && { adb shell input text 1234; adb shell input keyevent 66; sleep 3; continue; }; press "more" || press "i agree|agree|next|start|continue|done" || { adb emu finger touch 1 > /dev/null; sleep 0.4; adb emu finger remove > /dev/null; }; sleep 1.2; echo "$T" | grep -qi "fingerprint added" && break; done
fin() { adb emu finger touch $1 > /dev/null; sleep 0.6; adb emu finger remove > /dev/null; sleep 3; }
pic 55-enrolled; demo --es do lockoff; sleep 2; adb shell input keyevent 3; power 5; power 3; ok "CONTROL: without the panel, before" 70-c0; fin 1; ok "CONTROL: after the finger" 71-c1; adb logcat -d | grep -E "Biometric|KeyguardViewM|KeyguardUpdate|Bouncer" | tail -60 | cut -c1-220 > out/control-sysui.txt; adb logcat -c; demo --es do lockon; sleep 5; adb shell dumpsys fingerprint | grep -i -m3 "count\|enroll"
adb shell input keyevent 3; sleep 1; adb logcat -c; power 5; power 3; ok "locked, before the finger" 56-before; adb emu finger touch 1 > /dev/null; sleep 0.5; adb emu finger remove > /dev/null; sleep 2.5; sleep 4; ok "after the right finger" 57-after
power 5; power 3; adb emu finger touch 7 > /dev/null; sleep 0.5; adb emu finger remove > /dev/null; sleep 2; ok "after a wrong finger" 58-wrong; adb emu finger remove > /dev/null; adb emu finger touch 1 > /dev/null; sleep 0.5; adb emu finger remove; sleep 6; ok "then the right one" 59-right; demo --es do aod --ez on true; sleep 1; power 7; ok "always-on" 60-aod; dt; sleep 4; ok "panel out of it" 61-out; adb emu finger touch 1 > /dev/null; sleep 0.5; adb emu finger remove > /dev/null; sleep 6; ok "finger after that" 62-in
adb logcat -d | grep -E "Keyguard|Biometric|Bouncer|UnlockActivity" | tail -500 | cut -c1-260 > out/sysui.txt; # 
adb logcat -d | grep -E "no answer for|Skipped [0-9]+ frames|Slow (dispatch|delivery).*spicylyrics|died|am_kill|am_proc|Davey" | cut -c1-300 | tail -60 > out/hang.txt; logs lock-log; adb logcat -d -v time -s LockLog:I > out/locklog.txt
