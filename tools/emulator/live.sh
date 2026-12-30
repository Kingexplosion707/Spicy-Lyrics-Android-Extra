#!/bin/bash
# Live updates hidden with the status bar, and every app's switch put back.
. tools/emulator/lib.sh
exec > >(tee -a out/live.txt) 2>&1
adb_long() { $ANDROID_HOME/platform-tools/adb "$@"; }
APK=
fake() { adb shell pkill -f FakeShizuku; sleep 0.5; local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); (adb_long shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.FakeShizuku $*" >> out/fake.txt 2>&1 &); sleep 4; }
probe() { adb shell "CLASSPATH=/data/local/tmp/probe.apk exec app_process /system/bin com.tx24.spicyplayer.demo.ChipProbe $*"; }
set() { demo --es do set "$@"; sleep 1.5; }
all() { probe all | tr '\n\r' '  '; }
watch() { adb shell "ps -A -o PID,PPID,ARGS | grep spicy_live | grep -v grep" | tr -d '\r' | awk '{print $1"<"$2}' | tr '\n' ' '; }
bar() { adb exec-out screencap -p > /tmp/b.png; python3 - "$1" <<'PY' || cp /tmp/b.png out/$1.png
import sys
from PIL import Image
im=Image.open('/tmp/b.png').convert('RGB'); im.crop((0,0,im.width,170)).save('out/%s.png'%sys.argv[1])
PY
}
say() { bar "$1"; note "$1 | $(all) | watch: $(watch)"; }
home() { adb shell input keyevent 3; sleep 1.5; }
open_app() { adb shell am start -W -n $P/com.tx24.spicyplayer.MainActivity > /dev/null; sleep 4; }
pip install -q pillow 2>/dev/null
setup; adb push app-debug.apk /data/local/tmp/probe.apk > /dev/null
# One that the user had switched off, and one switched off and on again.
probe list; fake; home; demo --es do live; sleep 3; say l0-before
C=$(probe all | tr ' ' '\n' | tr -d '\r' | grep -v debug | head -1); note "another app: $C"
OTHER=$(adb shell pm list packages | tr -d '\r' | grep -m1 -E "dialer|deskclock" | cut -d: -f2); note "one the user switched off, by hand: "; adb shell cmd appops get --uid $OTHER POST_PROMOTED_NOTIFICATIONS
# Android 16 has them off unless the user says otherwise.
U=$(adb shell pm list packages -U $P | grep -o 'uid:[0-9]*' | head -1 | cut -d: -f2); [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 36 ] && { probe setCanBePromoted $P $U true true; demo --es do live; sleep 2; say l0-allowed; }
set --es overlayHideBar Always --ez autoPip false; adb shell am force-stop $P; sleep 1; open_app; fake; home; demo --es do live; note "== Always"; sleep 5; say l1-always
adb shell cmd statusbar expand-notifications; sleep 2; pic l2-shade; adb shell cmd statusbar collapse; sleep 1
demo --es do live --es text "5 min"; sleep 3; say l3-posted-again; adb shell am start -a android.intent.action.DIAL > /dev/null; sleep 3; say l4-dialer; home
note "== the switch for it"; set --ez overlayHideLive false; sleep 2; say l5-shown; set --ez overlayHideLive true; sleep 2; say l6-hidden
note "== off"; set --es overlayHideBar Off; sleep 2; say l7-off
note "== the app is ended while it's on"; set --es overlayHideBar Always; sleep 3; say l8-on; adb shell am force-stop $P; sleep 4; say l9-ended
fake; open_app; home; demo --es do live; sleep 6; say l10-again
note "== Shizuku stops, then the app"; adb shell pkill -f FakeShizuku; sleep 3; say l11-no-shizuku; adb shell am force-stop $P; sleep 36; say l12-ended
fake; open_app; fake; home; demo --es do live; sleep 6; say l13-again
note "== only while lyrics show"; set --es overlayHideBar Lyrics --es overlayStyle StatusBar --ez overlayLyrics true --ez overlayHideOnWallpaper false --ez autoPip false; sleep 12; say l14-no-lyrics
demo --es do song; open_app; home; adb shell am start -a android.intent.action.DIAL > /dev/null; sleep 8; say l15-lyrics; pic l15-full
set --es overlayHideBar Always; home; sleep 2; say l16-always
demo --es do page --es page FloatingLyrics; sleep 5; pic l16-page; sw 540 1800 540 900 400; sleep 2; pic l16-page2; home
note "== updated"; adb install -r -g app-debug.apk | tail -1; sleep 5; say l17-updated; fake; open_app; home; sleep 5; say l18-running
note "== removed"; adb uninstall $P; sleep 5; note "removed | $(all) | watch: $(watch) | mark: $(adb shell cat /data/local/tmp/.spicy_live)"
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"; adb logcat -d -v time | grep -E "FATAL|AndroidRuntime|W/Shade" | tail -30
