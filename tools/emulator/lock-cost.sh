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
note "8 cost: screen off, then on and still, 20 s each"
cpu() { local p=$(adb shell pidof $P | tr -d '\r'); adb shell cat /proc/$p/stat | awk '{print $14+$15}'; }
power 6; a=$(cpu); sleep 20; b=$(cpu); note "off: $((b-a)) ticks of 2000"; power 5; adb shell dumpsys gfxinfo $P reset > /dev/null; a=$(cpu); sleep 20; b=$(cpu); note "on, playing: $((b-a)) ticks; $(frames)"
tap "Pause"; sleep 6; m() { adb shell dumpsys gfxinfo $P reset > /dev/null; a=$(cpu); sleep 10; b=$(cpu); note "$1: $((b-a)) ticks of 1000; $(frames | cut -c1-60)"; pic "$2"; }; m "paused" 60-paused
demo --es do set --es lockPanelBack Black; sleep 3; m "paused, black" 61-black; demo --es do set --ez shadeSeconds false --es shadeSeek Bar; sleep 2; m "paused, plain bar" 62-bar
demo --es do set --ez shadeDuoLyrics false; sleep 2; m "paused, no lyrics" 63-nolyrics; demo --es do set --ez lockPanelNotes false; sleep 2; m "and no notifications" 64-nonotes
adb shell dumpsys gfxinfo $P reset > /dev/null; sleep 6; adb shell dumpsys gfxinfo $P | grep -E "^Window:|Stats since|Total frames|ViewRootImpl|/com|lock screen" | head -20; adb shell dumpsys activity processes $P | grep -i -m3 "wallpaper\|overlay"
demo --es do set --ez shadeDuoLyrics true; tap "Play"; sleep 1; sw 540 2270 540 1300 180; sleep 6; adb shell input text 1234; adb shell input keyevent 66; sleep 6; m "unlocked, at home, playing" 65-home; power 4; power 4
note "10 a stuck main thread, then crashes"
adb logcat -c; demo --es do hang & sleep 9; ok "stuck: Android's own is back" 40-stuck; adb logcat -d | grep -E "Process.*$P.*(died|has died)|LockGuard|am_proc_died" | tail -3; sleep 12; demo --es do lockstate; adb logcat -d -s Demo:I | tail -2; ok "after a restart" 41-restart
demo --es do crash; sleep 14; demo --es do lockstate; adb logcat -d -s Demo:I | tail -1; ok "after crashes" 42-crashed; adb shell settings get secure enabled_accessibility_services
sw 540 2270 540 1300 180; sleep 2.5; ok "Android's own PIN screen" 43-own
adb logcat -d | grep -E "Keyguard|Biometric|Bouncer|UnlockActivity" | tail -500 | cut -c1-260 > out/sysui.txt; # 
logs lock-log; adb logcat -d -v time -s LockLog:I > out/locklog.txt
