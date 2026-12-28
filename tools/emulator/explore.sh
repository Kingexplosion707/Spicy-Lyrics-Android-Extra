#!/bin/bash
export PATH=$PATH:$ANDROID_HOME/platform-tools
mkdir -p out; cd out
s() { echo "=== $*"; adb shell "$@" 2>&1 | head -${N:-60}; }
{
s getprop ro.build.fingerprint
s cmd statusbar help
N=80 s cmd connectivity help
s cmd uimode help
s cmd location help
s cmd sensor_privacy help
s cmd power help
s cmd nfc help
s cmd bluetooth_manager help
N=30 s cmd tethering help
s cmd netpolicy help
s cmd notification help
s cmd audio help
s settings get secure sysui_qs_tiles
s settings list secure
s settings list system
s cmd display help
s "pm list packages | sort"
s "cmd package query-services -a android.service.quicksettings.action.QS_TILE --brief"
} > cmds.txt
adb shell cmd notification post -t "Hello" tag1 "A test notification" > /dev/null
w() { adb shell uiautomator dump --windows /sdcard/w.xml > /dev/null 2>&1; adb pull /sdcard/w.xml w-$1.xml > /dev/null 2>&1; adb shell dumpsys window windows | grep -E 'Window #|mFrame|touchable region|mAttrs' > win-$1.txt; adb exec-out screencap -p > $1.png; }
w home
adb shell cmd statusbar expand-notifications; sleep 2; w notif
adb shell cmd statusbar expand-settings; sleep 2; w qs
adb shell cmd statusbar collapse; sleep 1; w collapsed
adb shell input swipe 500 1200 500 1700 200; sleep 2; w homeswipe
adb shell cmd statusbar collapse
adb shell input keyevent 26; sleep 2; adb shell input keyevent 26; sleep 2; w lock
ls -la
