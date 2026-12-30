#!/bin/bash
# "Always" really is always: a picture of every place the status bar could show.
. tools/emulator/lib.sh
exec > >(tee -a out/everywhere.txt) 2>&1
adb_long() { $ANDROID_HOME/platform-tools/adb "$@"; }
fake() { adb shell pkill -f FakeShizuku; sleep 0.5; local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); (adb_long shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.FakeShizuku $*" >> out/fake.txt 2>&1 &); sleep 4; }
set() { demo --es do set "$@"; sleep 1.2; }
held() { adb shell dumpsys statusbar | tr -d '\r' | grep -E "pkg=com.android.shell|mDisabled1=" | tr '\n' ' ' | cut -c1-140; }
home() { adb shell input keyevent 3; sleep 1.5; }
shot() { note "$1 | $(held)"; pic $1; }
setup; adb shell locksettings set-disabled false; adb shell svc power stayon false
adb shell pm grant com.android.camera2 android.permission.CAMERA; adb shell pm grant com.android.camera2 android.permission.RECORD_AUDIO; adb shell pm grant com.android.camera2 android.permission.ACCESS_FINE_LOCATION
demo --es do on; fake; set --ez autoPip false --es overlayStyle StatusBar --ez overlayLyrics true --ez overlayHideOnWallpaper false --es overlayHideBar Always; demo --es do song; demo --es do notes; adb shell am start -W -n $P/com.tx24.spicyplayer.MainActivity > /dev/null; sleep 4
home; sleep 3; shot e01-home
adb shell am start -a android.intent.action.DIAL > /dev/null; sleep 4; shot e02-dialer
adb shell am start -a android.settings.SETTINGS > /dev/null; sleep 3; shot e03-settings
adb shell input keyevent 187; sleep 2.5; shot e04-switcher; home
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; adb shell am start -a android.intent.action.DIAL > /dev/null; sleep 4; shot e05-sideways; adb shell settings put system user_rotation 0; home
OLD=$(adb shell cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN | tail -1 | tr -d '\r'); adb shell cmd package set-home-activity $P/com.tx24.spicyplayer.demo.BareHome; home; sleep 1; shot e06-launcher-hiding-it; adb shell cmd package set-home-activity $OLD; home
adb_long emu gsm call 5551234; sleep 4; shot e07-ringing; adb shell input keyevent 5; sleep 4; home; shot e08-in-call; adb shell am start -a android.settings.SETTINGS > /dev/null; sleep 3; shot e09-in-call-app; adb_long emu gsm cancel 5551234; sleep 3; home
adb shell am start -a android.media.action.VIDEO_CAMERA > /dev/null; sleep 5; for k in 1 2 3; do adb shell uiautomator dump /sdcard/u.xml > /dev/null; adb shell grep -q -i "next\|continue" /sdcard/u.xml && adb shell input keyevent 61 && adb shell input keyevent 66; sleep 1; done; shot e10-camera; home
adb shell input keyevent 26; sleep 2; adb shell input keyevent 224; sleep 2; shot e11-lock
sw 540 1900 540 500 200; sleep 2.5; shot e12-unlocked
adb shell settings put secure doze_enabled 1; adb shell settings put secure doze_always_on 1; adb shell input keyevent 26; sleep 6; note "display: $(adb shell dumpsys display | grep -m1 -o 'mScreenState=[A-Z_]*')"; shot e13-always-on; adb shell input keyevent 224; sleep 1; adb shell wm dismiss-keyguard; sleep 2
sw 700 20 720 1400 90; sleep 2; shot e14-our-panel; closeit
note "== a restart"; adb_long reboot; sleep 5; adb_long wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 2; done; sleep 15; adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 3; note "app running: $(adb shell pidof $P)"; shot e15-restarted-no-Shizuku; fake; sleep 3; adb shell am start -a android.intent.action.DIAL > /dev/null; sleep 4; shot e16-Shizuku-back
sw 700 20 720 1400 90; sleep 2; note "and the control centre: $(ours)"; closeit
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"
