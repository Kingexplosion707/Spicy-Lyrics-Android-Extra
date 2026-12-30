#!/bin/bash
# The lock screen panel on a phone with a PIN: waking, unlocking, always-on displays, and what comes over it.
. tools/emulator/lib.sh
exec > >(tee -a out/lock.txt) 2>&1
who() { adb shell dumpsys window windows | awk '/Window #/{w=$0} /mHasSurface=true/{if (w ~ /Spicy Lyrics lock screen/) f=1} END{printf f?"PANEL_THERE ":"no_panel "}'; adb shell dumpsys window | grep -m1 mCurrentFocus | tr -d '\r'; }
lk() { adb logcat -d -v time -s LockLog:I | tail -${1:-1} | cut -c1-260; }
ok() { note "$1 | $(who) | $(lk)"; pic "$2"; }
power() { adb shell input keyevent 26; sleep ${1:-2}; }
locked() { adb shell dumpsys window policy 2>/dev/null | grep -m1 -E "mIsShowing|showing=" | tr -d '\r '; }
rec() { adb emu screenrecord start --fps 30 --size 432x960 --time-limit 60 $PWD/out/$1.webm > /dev/null; sleep 1; }
cut_() { adb emu screenrecord stop > /dev/null; sleep 2; ffmpeg -loglevel error -y -i out/$1.webm -vf "fps=15,mpdecimate=hi=200:lo=100:frac=0.05,scale=150:-1,tile=14x4" -frames:v 1 -vsync 0 out/$1-sheet.png; ls -la out/$1* ; rm -f out/$1.webm; }
setup; small
adb shell svc power stayon false; adb shell settings put system screen_off_timeout 600000
adb shell locksettings set-pin 1234; adb shell settings put secure lock_screen_lock_after_timeout 0
adb shell input keyevent 3; sleep 1; demo --es do song; demo --es do notes; sleep 1
demo --es do lockon; sleep 6; demo --es do lockstate
note "1 wake"
adb logcat -c; power 4; note "off: $(lk 3)"; power 3; ok "woken" 01-woken; nodes
rec wake; power 3; power 3; cut_ wake
note "2 half a swipe, let go, then a swipe, cancelled, then the PIN"
M="adb shell input motionevent"; $M DOWN 324 1300; for y in 1280 1260 1240 1220; do $M MOVE 324 $y; done; pic 02-half; $M UP 324 1220; sleep 1.5; ok "let go" 03-letgo
sw 540 2100 540 900 200; sleep 2.5; ok "asking" 04-pin; adb shell input keyevent 4; sleep 2.5; ok "cancelled" 05-cancelled
sw 540 2100 540 900 200; sleep 2.5; adb shell input text 1234; adb shell input keyevent 66; sleep 3; ok "unlocked" 06-unlocked; locked
note "3 a notification opened needs the PIN"
power; power 3; tap "Course schedule" 50 2.5; ok "asked for it" 07-note-pin; adb shell input text 1234; adb shell input keyevent 66; sleep 4; ok "opened" 08-note-open; adb shell input keyevent 3; sleep 1
note "4 what comes over it"
power; power 3; ok "locked again" 09-again
adb emu gsm call 5551234 > /dev/null; sleep 6; ok "ringing" 10-ringing; adb emu gsm cancel 5551234 > /dev/null; sleep 4; ok "after the call" 11-after-call
tap "Camera" 50 6; ok "camera" 12-camera; adb shell input keyevent 4; sleep 3; ok "after the camera" 13-after-camera
adb shell am start -a com.android.phone.EmergencyDialer.DIAL > /dev/null; sleep 4; ok "emergency dialer" 14-emergency; adb shell input keyevent 4; sleep 3; ok "after it" 15-after-emergency
demo --es do global --ei n 6; sleep 2; ok "power menu" 16-power; adb shell input keyevent 4; sleep 2.5; ok "after it" 17-after-power
adb shell am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 8 --ez android.intent.extra.alarm.SKIP_UI true > /dev/null; sleep 11; ok "timer ringing" 18-timer; adb shell input keyevent 4; sleep 3; ok "after it" 19-after-timer
sw 540 12 540 900 250; sleep 3; ok "pull from the top" 20-top; adb shell input keyevent 4; sleep 3; ok "after it" 21-after-top
adb shell input keyevent 24; sleep 1; ok "volume" 22-volume; sleep 3
note "5 privacy"
adb shell settings put secure lock_screen_allow_private_notifications 1; power; power 3; ok "private ones said" 23-says; adb shell settings put secure lock_screen_allow_private_notifications 0
adb shell settings put secure lock_screen_show_notifications 0; power; power 3; ok "none" 24-none; adb shell settings put secure lock_screen_show_notifications 1
note "6 looks"
for b in Colours Black Picture Auto; do demo --es do set --es lockPanelBack $b; sleep 1; power 1.5; power 3; ok "$b" 25-$b; done
note "7 this app's always-on display"
demo --es do aod --ez on true; sleep 2; adb logcat -c; rec aod; power 6; pic 30-aod; note "always-on: $(who) $(lk 4)"
sw 540 1000 540 1000 60; sleep 3; ok "tapped away" 31-from-aod; cut_ aod
power 6; ok "always-on again" 32-aod2; power 3; ok "off for real" 33-off; power 3; ok "woken" 34-woken
adb shell settings put system screen_off_timeout 5000; sleep 14; ok "timed out to always-on" 35-timeout; adb shell settings put system screen_off_timeout 600000
sw 540 1000 540 1000 60; sleep 3; sw 540 2100 540 900 200; sleep 2.5; adb shell input text 1234; adb shell input keyevent 66; sleep 3; ok "unlocked out of it" 36-unlocked
demo --es do aod --ez on false; sleep 1
note "8 cost: screen off, then on and still, 20 s each"
cpu() { local p=$(adb shell pidof $P | tr -d '\r'); adb shell cat /proc/$p/stat | awk '{print $14+$15}'; }
power 6; a=$(cpu); sleep 20; b=$(cpu); note "off: $((b-a)) ticks of 2000"; power 5; adb shell dumpsys gfxinfo $P reset > /dev/null; a=$(cpu); sleep 20; b=$(cpu); note "on, playing: $((b-a)) ticks; $(frames)"
tap "Pause"; sleep 3; adb shell dumpsys gfxinfo $P reset > /dev/null; a=$(cpu); sleep 20; b=$(cpu); note "on, paused: $((b-a)) ticks; $(frames)"
note "9 sideways and back"; adb shell settings put system accelerometer_rotation 0
note "10 a stuck main thread, then crashes"
adb logcat -c; demo --es do hang & sleep 9; ok "stuck: Android's own is back" 40-stuck; adb logcat -d | grep -E "Process.*$P.*(died|has died)|LockGuard|am_proc_died" | tail -3; sleep 12; demo --es do lockstate; adb logcat -d -s Demo:I | tail -2; ok "after a restart" 41-restart
demo --es do crash; sleep 14; demo --es do lockstate; adb logcat -d -s Demo:I | tail -1; ok "after crashes" 42-crashed; adb shell settings get secure enabled_accessibility_services
sw 540 2100 540 900 200; sleep 2.5; ok "Android's own PIN screen" 43-own
logs lock-log; adb logcat -d -v time -s LockLog:I > out/locklog.txt
