#!/bin/bash
# The lock screen panel on a phone with a PIN: waking, unlocking, always-on displays, and what comes over it.
. tools/emulator/lib.sh
exec > >(tee -a out/lock.txt) 2>&1
adb logcat -G 16M
who() { adb shell dumpsys window windows | awk '/Window #/{w=$0} /mHasSurface=true/{if (w ~ /Spicy Lyrics lock screen/) f=1} END{printf f?"PANEL_THERE ":"no_panel "}'; adb shell dumpsys window | grep -m1 mCurrentFocus | tr -d '\r'; }
lk() { adb logcat -d -v time -s LockLog:I | tail -${1:-1} | cut -c1-260; }
ok() { note "$1 | $(who) | $(lk)"; pic "$2"; }
power() { adb shell input keyevent 26; sleep ${1:-2}; }
dt() { adb shell "input tap 324 1100; input tap 324 1100"; }
locked() { adb shell dumpsys window policy 2>/dev/null | grep -m1 -E "mIsShowing|showing=" | tr -d '\r '; }
rec() { adb emu screenrecord start --fps 30 --size 432x960 --time-limit 60 $PWD/out/$1.webm > /dev/null; sleep 1; }
cut_() { adb emu screenrecord stop > /dev/null; sleep 2; ffmpeg -loglevel error -y -i out/$1.webm -vf "fps=15,mpdecimate=hi=200:lo=100:frac=0.05,scale=150:-1,tile=14x4" -frames:v 1 -vsync 0 out/$1-sheet.png; ls -la out/$1* ; rm -f out/$1.webm; }
setup; small
adb shell svc power stayon true; adb shell settings put system screen_off_timeout 600000
adb shell locksettings set-pin 1234; adb shell settings put secure lock_screen_lock_after_timeout 0
adb shell input keyevent 3; sleep 1; demo --es do song; demo --es do notes; sleep 1
demo --es do set --es lockPanelBack Colours; demo --es do lockon; sleep 6; demo --es do lockstate
note "Android's own always-on display, where the emulator can be talked into one"
adb root; sleep 3; adb wait-for-device
f() { adb shell cmd overlay fabricate --target "$1" --name "$2" "$3" "$4" "$5"; adb shell cmd overlay enable --user 0 "com.android.shell:$2"; }
f android dz1 android:bool/config_dozeAlwaysOnDisplayAvailable 0x12 0x1
f android dz2 android:string/config_dozeComponent string com.android.systemui/com.android.systemui.doze.DozeService
f com.android.systemui dz3 com.android.systemui:bool/doze_display_state_supported 0x12 0x1
adb shell cmd overlay list | grep -i shell; adb shell settings put secure doze_always_on 1; adb shell settings put secure doze_enabled 1
adb shell "stop; start"; sleep 12; for i in $(seq 1 40); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && adb shell pidof com.android.systemui > /dev/null && break; sleep 2; done; sleep 12
adb shell input keyevent 82; sleep 1; adb shell input text 1234; adb shell input keyevent 66; sleep 3; demo --es do song; demo --es do notes; sleep 3; demo --es do lockstate
ds() { adb shell dumpsys display | grep -m1 -i "mScreenState=\|mGlobalDisplayState" | tr -d '\r '; adb shell dumpsys power | grep -m1 mWakefulness= | tr -d '\r '; }
rec doze; power 7; ds; pic 50-doze; note "dozing: $(who) $(lk 3)"; adb shell cmd notification post -t "While dozing" tag9 "Something new" > /dev/null; sleep 2; ds; pic 51-doze-note; note "a notification: $(who) $(lk 2)"; sleep 6
power 4; ds; ok "woken from it" 52-doze-woken; power 7; ds; ok "dozing again" 53-doze2; cut_ doze
adb shell input keyevent 224; sleep 3; ok "woken by wakeup" 54-wakeup
note "a fingerprint"
adb shell dumpsys fingerprint | head -12
txt() { timeout 25 adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -o 'text="[^"]\+"[^>]*bounds="[^"]*"' | sed -E 's/text="([^"]+)".*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]"/\2 \3 \4 \5 \1/'; }
press() { local l; l=$(echo "$T" | grep -m1 -iE " ($1)\$") || return 1; read -r a b c d t <<< "$l"; adb shell input tap $(((a+c)/2)) $(((b+d)/2)); echo "   pressed $t"; }
sw 540 2270 540 1300 180; sleep 2.5; adb shell input text 1234; adb shell input keyevent 66; sleep 3
adb shell am start -a android.settings.FINGERPRINT_ENROLL > /dev/null; sleep 4
for i in $(seq 1 22); do T=$(txt); echo "-- $(echo "$T" | cut -d' ' -f5- | tr '\n' '|' | cut -c1-160)"; echo "$T" | grep -qi "re-enter\|enter your pin" && { adb shell input text 1234; adb shell input keyevent 66; sleep 3; continue; }; press "more" || press "i agree|agree|next|start|continue|done" || { adb emu finger touch 1 > /dev/null; sleep 0.4; adb emu finger remove > /dev/null; }; sleep 1.2; echo "$T" | grep -qi "fingerprint added" && break; done
pic 55-enrolled; adb shell dumpsys fingerprint | grep -i -m3 "count\|enroll"
adb shell input keyevent 3; sleep 1; adb logcat -c; power 5; power 3; ok "locked, before the finger" 56-before; adb emu finger touch 1 > /dev/null; sleep 0.5; adb emu finger remove > /dev/null; sleep 2.5; ok "after the right finger" 57-after
power 5; power 3; adb emu finger touch 7 > /dev/null; sleep 0.5; adb emu finger remove > /dev/null; sleep 2; ok "after a wrong finger" 58-wrong
logs lock-log; adb logcat -d -v time -s LockLog:I > out/locklog.txt
