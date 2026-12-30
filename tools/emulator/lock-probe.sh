#!/bin/bash
# The panel on this Android's lock screen, first told apart as build 293 did and then as now.
. tools/emulator/lib.sh
exec > >(tee -a out/lock.txt) 2>&1
adb logcat -G 16M
power() { adb shell input keyevent 26; sleep ${1:-2}; }
round() {
  adb shell input keyevent 3; sleep 1; demo --es do song; demo --es do notes; sleep 1; demo --es do lockon; sleep 6
  adb logcat -c; note "$1: wake"; power 3; power 4; pic $1-wake; adb shell dumpsys accessibility | grep -i window | cut -c1-400 | head -60 > out/$1-a11y.txt
  adb shell dumpsys window | grep -m1 mCurrentFocus
  note "$1: by the always-on display"; power 2; power 2; demo --es do aod --ez on true; sleep 3; power 10; pic $1-aod; adb shell input tap 324 620; sleep 0.4; pic $1-after1; sleep 3; pic $1-after2
  note "$1: a pull from the top"; sw 540 12 540 900 250; sleep 1.5; pic $1-top1; sleep 5; pic $1-top2; adb shell input keyevent 4; sleep 3; pic $1-top3
  note "$1: the PIN"; sw 540 2270 540 1300 180; sleep 1.5; pic $1-pin1; sleep 5; pic $1-pin2; adb shell input text 1234; adb shell input keyevent 66; sleep 4; pic $1-home
  adb logcat -d -v time -s LockLog:I > out/$1-log.txt; grep -E " -> " out/$1-log.txt | cut -c7-190
}
setup; small
adb shell svc power stayon true; adb shell locksettings set-pin 1234; adb shell settings put secure lock_screen_lock_after_timeout 0
demo --es do set --ez oldLock true; round old
demo --es do set --ez oldLock false; round new
logs lock-log
