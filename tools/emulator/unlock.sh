#!/bin/bash
# Quick pulls right after unlocking, with and without Shizuku, and on a launcher that hides the bar.
. tools/emulator/lib.sh
exec > >(tee -a out/unlock.txt) 2>&1
adb_long() { $ANDROID_HOME/platform-tools/adb "$@"; }
fake() { adb shell pkill -f FakeShizuku; sleep 0.5; local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); (adb_long shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.FakeShizuku $*" >> out/fake.txt 2>&1 &); sleep 4; }
seen() { adb shell logcat -b events -d | grep -c notification_panel_revealed; }
stock() { adb shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus | grep -c "NotificationShade"; }
home() { adb shell input keyevent 3; sleep 1.5; }
unlocks() { # name
  local o=0 left=0; adb shell logcat -b events -c; for wait in 0 0.1 0.2 0.3 0.5 0 0.1 0.2 0.3 0.5; do
  adb shell input keyevent 26; sleep 1.5; adb shell input keyevent 224; sleep 1
  adb shell "wm dismiss-keyguard; sleep $wait; input swipe 700 5 710 500 60; sleep 0.2; input swipe 700 5 710 1400 90"; sleep 2.5
  [ "$(ours)" = OURS_OPEN ] && o=$((o+1)); left=$((left+$(stock))); closeit; closeit; adb shell cmd statusbar collapse; sleep 0.8; done
  note "$1: 10 unlocks, ours open after $o, the phone's own came $(seen) times and was still there $left times"; }
setup; adb shell locksettings set-disabled false; adb shell svc power stayon false
demo --es do on; sleep 5; home; unlocks "without Shizuku"
OLD=$(adb shell cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN | tail -1 | tr -d '\r'); adb shell cmd package set-home-activity $P/com.tx24.spicyplayer.demo.BareHome; home; unlocks "without Shizuku, a launcher that hides the bar"
fake; sleep 2; unlocks "with Shizuku, a launcher that hides the bar"; adb shell cmd package set-home-activity $OLD; home; unlocks "with Shizuku"
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"
