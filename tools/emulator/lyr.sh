#!/bin/bash
# Live updates hidden with the status bar, and every app's switch put back.
. tools/emulator/lib.sh
exec > >(tee -a out/lyr.txt) 2>&1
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
fake; demo --es do set --es overlayHideBar Lyrics --es overlayStyle StatusBar --ez overlayLyrics true --ez overlayHideOnWallpaper false --ez autoPip false; sleep 1; adb shell am force-stop $P; sleep 1; open_app; fake; demo --es do live; home; sleep 3; say y0-no-lyrics
demo --es do song; open_app; home; adb shell am start -a android.intent.action.DIAL > /dev/null; for i in 1 2 3 4; do sleep 8; say y1-lyrics$i; done; pic y1-full
adb shell input keyevent 127; adb shell cmd media_session dispatch pause; sleep 4; say y2-paused; sleep 10; say y3-later; adb shell cmd media_session dispatch play; sleep 6; say y4-playing
adb shell am force-stop $P; sleep 4; say y5-ended
open_app; fake; demo --es do page --es page Device; sleep 6; pic y6-page; for k in 1 2 3 4 5; do sw 540 1900 540 900 500; sleep 2; pic y7-page$k; done
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"; adb logcat -d -v time | grep -E "FATAL|W/Shade" | tail -30
