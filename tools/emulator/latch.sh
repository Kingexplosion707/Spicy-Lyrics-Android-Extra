#!/bin/bash
. tools/emulator/lib.sh
exec > >(tee -a out/latch.txt) 2>&1
SHIZUKU=${SHIZUKU:-1}
adb_long() { $ANDROID_HOME/platform-tools/adb "$@"; }
fake() { adb shell pkill -f FakeShizuku; sleep 0.5; local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); (adb_long shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.FakeShizuku $*" >> out/fake.txt 2>&1 &); sleep 4; }
set() { demo --es do set "$@"; sleep 1.2; }
# How often the phone's own panel came into view since the last clear.
clear_seen() { adb shell logcat -b events -c; }
seen() { adb shell logcat -b events -d | grep -c notification_panel_revealed; }
held() { adb shell dumpsys statusbar | tr -d '\r' | grep -E "pkg=com.android.shell|mDisabled1=" | tr '\n' ' ' | cut -c1-260; }
stock() { adb shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus | grep -o "NotificationShade" || echo no; }
home() { adb shell input keyevent 3; sleep 1.5; }
settings_app() { adb shell am start -a android.settings.SETTINGS > /dev/null; sleep 3; }
bare() { adb shell am start -n $P/com.tx24.spicyplayer.demo.FullScreen --ez peek $1 > /dev/null; sleep 3; }
flicks() { # name
  local n=0 o=0; clear_seen; for ms in 40 60 90 140 260 60 90 40; do sw 700 20 720 1400 $ms; sleep 1.4; [ "$(ours)" = OURS_OPEN ] && o=$((o+1)); closeit; sleep 0.5; n=$((n+1)); done
  note "$1: $n pulls, ours came $o times, the phone's own came $(seen) times"; }
setup; adb shell locksettings set-disabled false
[ $SHIZUKU = 1 ] && fake
demo --es do on; sleep 5; note "Shizuku $SHIZUKU; at rest: $(held)"
adb shell logcat -b events -c
settings_app; flicks "over an app"
home; flicks "over the home screen"
doubles() { # name: two quick pulls, the second right behind the first
  local n=0 o=0; clear_seen; for gap in 0.05 0.1 0.2 0.3 0.4 0.05 0.1 0.2 0.3 0.4; do adb shell "input swipe 700 5 710 500 60; sleep $gap; input swipe 700 5 710 1400 90"; sleep 1.4; [ "$(ours)" = OURS_OPEN ] && o=$((o+1)); closeit; closeit; sleep 0.5; n=$((n+1)); done
  note "$1, two quick pulls: $n times, ours open after $o, the phone's own came $(seen) times"; }
note "== a tap, then a pull right after"
for gap in 0 0.05 0.15 0.3; do settings_app; clear_seen; adb shell "input tap 700 40; sleep $gap; input swipe 700 20 720 1400 90"; sleep 1.5; note "gap $gap: $(ours), the phone's own $(seen)"; closeit; sleep 0.6; closeit; done
note "== held while the finger is down"; settings_app; adb shell input motionevent DOWN 700 20; sleep 0.4; note "down: $(held)"; for y in 60 120 260 500 900; do adb shell input motionevent MOVE 700 $y; done; note "moving: $(held)"; pic l1; adb shell input motionevent UP 700 900; sleep 2; note "after: $(held) $(ours)"; closeit
note "== opened another way: ours takes over"; clear_seen; adb shell cmd statusbar expand-notifications; sleep 2.5; note "$(ours), stock focus $(stock), seen $(seen)"; closeit; sleep 1; adb shell cmd statusbar collapse; sleep 1; for i in 1 2 3; do adb shell cmd statusbar expand-notifications; sleep 2.5; note "again $i: $(ours), stock focus $(stock)"; closeit; sleep 1; done
note "== the phone's own, asked for by a hold on the bar"; set --es shadeBarHold PhonePanel; clear_seen; adb shell input swipe 700 40 700 40 900; sleep 3; note "stock focus $(stock), seen $(seen), $(ours)"; pic l2; adb shell cmd statusbar collapse; sleep 2; set --es shadeBarHold Off
note "== an app that hides the bar for good"; for p in false true; do bare $p; note "peek $p: $(held)"; clear_seen; sw 700 10 700 1300 200; sleep 1.5; note "first pull: $(ours), the phone's own $(seen)"; sw 700 20 700 1300 200; sleep 1.5; note "second pull: $(ours), the phone's own $(seen)"; pic l3-$p; closeit; home; sleep 1; note "left: $(held)"; done
note "== a launcher that hides the bar"; OLD=$(adb shell cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN | tail -1 | tr -d '\r'); adb shell cmd package set-home-activity $P/com.tx24.spicyplayer.demo.BareHome; home; sleep 2; focus; note "at rest: $(held)"; flicks "over that launcher"; doubles "over that launcher"
clear_seen; adb shell cmd statusbar expand-notifications; sleep 2.5; note "its own swipe down: $(ours)"; closeit; adb shell cmd package set-home-activity $OLD; home
bare false; doubles "in a full-screen app"; home
note "== the screen goes off in a full-screen app"; bare false; note "before: $(held)"; adb shell svc power stayon false; adb shell input keyevent 26; sleep 2; note "off: $(held)"; adb shell input keyevent 224; sleep 2; note "on, locked: $(held) $(adb shell dumpsys window | grep -m1 -o 'isKeyguardShowing=[a-z]*')"; clear_seen; sw 700 20 700 1500 300; sleep 2; note "pulled on the lock screen: $(ours), the phone's own $(seen)"; pic l4; adb shell cmd statusbar collapse; sleep 1; sw 540 2100 540 500 200; sleep 2; adb shell wm dismiss-keyguard; sleep 2; adb shell svc power stayon true; note "unlocked: $(held)"; home
settings_app; flicks "right after unlocking"
note "== a message while it's held"; bare false; demo --es do notes; sleep 1.5; pic l5; note "$(held)"; home
note "== the app is killed while it's held"; bare false; sleep 1; note "held: $(held)"; adb shell am force-stop $P; sleep 2; note "killed: $(held)"; clear_seen; sw 700 20 700 1500 300; sleep 2; note "the phone's own answers: $(seen)"; adb shell cmd statusbar collapse; sleep 1
demo --es do on; adb shell am start -W -n $P/com.tx24.spicyplayer.MainActivity > /dev/null; sleep 4; adb shell settings put secure enabled_accessibility_services $SVC; adb shell settings put secure accessibility_enabled 1; [ $SHIZUKU = 1 ] && fake; sleep 5; settings_app; sw 700 20 720 1400 90; sleep 2; note "back again: $(ours)"; closeit
if [ $SHIZUKU = 1 ]; then
note "== Shizuku stops while it's held"; bare false; note "held: $(held)"; adb shell pkill -f FakeShizuku; sleep 1; home; sleep 1; note "Shizuku gone: $(held)"; fake; sleep 2; note "Shizuku back: $(held)"
bare false; note "held: $(held)"; adb shell pkill -f FakeShizuku; sleep 1; settings_app; A=$(adb shell pidof $P); demo --es do off; sleep 5; note "gone, then switched off: $(held) process $A -> $(adb shell pidof $P)"; clear_seen; sw 700 20 700 1500 300; sleep 2; note "the phone's own answers: $(seen)"; adb shell cmd statusbar collapse
fake; demo --es do on; sleep 6; settings_app; sw 700 20 720 1400 90; sleep 2; note "on again: $(ours)"; closeit
fi
note "== switched off"; demo --es do off; sleep 3; note "$(held)"; clear_seen; sw 700 20 700 1500 300; sleep 2; note "the phone's own answers: $(seen)"
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"; adb logcat -d -v time | grep -E "FATAL|AndroidRuntime|W/Shade|Shade  " | tail -40
