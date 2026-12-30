#!/bin/bash
# Android's own status bar hidden through Shizuku.
. tools/emulator/lib.sh
exec > >(tee -a out/bare.txt) 2>&1
adb_long() { $ANDROID_HOME/platform-tools/adb "$@"; }
fake() { adb shell pkill -f FakeShizuku; sleep 0.5; local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); (adb_long shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.FakeShizuku $*" >> out/fake.txt 2>&1 &); sleep 4; }
set() { demo --es do set "$@"; sleep 1.2; }
held() { adb shell dumpsys statusbar | tr -d '\r' | grep -E "pkg=com.android.shell|mDisabled1=" | tr '\n' ' ' | cut -c1-260; }
home() { adb shell input keyevent 3; sleep 1.5; }
settings_app() { adb shell am start -a android.settings.SETTINGS > /dev/null; sleep 3; }
open_app() { adb shell am start -W -n $P/com.tx24.spicyplayer.MainActivity > /dev/null; sleep 4; }
# The top 60 dp only.
bar() { adb exec-out screencap -p > /tmp/b.png; python3 - "$1" <<'PY' || cp /tmp/b.png out/$1.png
import sys
from PIL import Image
im=Image.open('/tmp/b.png').convert('RGB'); im.crop((0,0,im.width,170)).save('out/%s.png'%sys.argv[1])
PY
}
pip install -q pillow 2>/dev/null
setup; adb shell locksettings set-disabled false
demo --es do notes; settings_app; bar b0-before
note "== switched on with the control centre off, as the app starts"; set --es overlayHideBar Always; fake; adb shell am force-stop $P; sleep 1; open_app; fake; note "$(held)"; bar b1-app; home; bar b2-home; settings_app; bar b3-settings
note "== with the control centre"; demo --es do on; sleep 5; for i in 1 2 3; do sw 700 20 720 1400 90; sleep 1.5; note "pull $i: $(ours)"; [ $i = 1 ] && pic b4-panel; closeit; sleep 0.6; done; note "after: $(held)"; bar b5-after
home; sw 700 20 720 1400 200; sleep 1.5; note "over home: $(ours)"; closeit
adb shell cmd statusbar expand-notifications; sleep 2; note "opened another way: $(ours) $(adb shell dumpsys window | grep -m1 mCurrentFocus | cut -c1-90) $(held)"; closeit; sleep 1; adb shell cmd statusbar expand-settings; sleep 2; note "and its tiles: $(ours)"; closeit; sleep 1
note "== the lock screen"; adb shell svc power stayon false; adb shell input keyevent 26; sleep 2; adb shell input keyevent 224; sleep 2; pic b6-lock; sw 700 20 700 1500 300; sleep 2; pic b7-lock-pulled; adb shell cmd statusbar collapse; sleep 1; adb shell wm dismiss-keyguard; sleep 2; adb shell svc power stayon true; home; note "$(held)"
note "== a call"; adb_long emu gsm call 5551234; sleep 4; pic b8-call; adb shell input keyevent 5; sleep 3; home; pic b9-in-call; adb_long emu gsm cancel 5551234; sleep 2; home
note "== the camera"; adb shell am start -a android.media.action.STILL_IMAGE_CAMERA > /dev/null; sleep 6; pic b10-camera; bar b10-camera-bar; home
note "== the emergency dialer"; adb shell am start -a com.android.phone.EmergencyDialer.DIAL > /dev/null; sleep 3; focus; pic b11-emergency; home
note "== System UI restarts"; adb shell su 0 pkill -f com.android.systemui || adb shell am crash com.android.systemui; sleep 12; adb shell input keyevent 224; adb shell wm dismiss-keyguard; sleep 2; settings_app; note "$(held)"; bar b12-restarted; sw 700 20 720 1400 200; sleep 2; note "still opens: $(ours)"; closeit
note "== only while lyrics show"; adb shell appops set $P SYSTEM_ALERT_WINDOW allow; set --es overlayHideBar Lyrics --es overlayStyle StatusBar --ez overlayLyrics true --ez overlayHideOnWallpaper false; note "none show: $(held)"; bar b13-none
set --ez autoPip false; demo --es do song; open_app; home; adb shell am start -a android.intent.action.DIAL > /dev/null; sleep 6; note "with a song: $(held)"; for k in 1 2 3; do bar b14-lyrics$k; sleep 2; done; set --es overlayHideBar Off; sleep 1; for k in 1 2 3; do bar b14-shown$k; sleep 2; done; adb shell dumpsys window windows | grep -A12 "Spicy Lyrics overlay\|lyrics overlay" | head -20; pic b14-full; set --es overlayHideBar Always; sleep 1; bar b15-always
note "== the app dies"; adb shell am force-stop $P; sleep 2; note "$(held)"; settings_app; bar b16-dead; open_app; fake; sleep 2; note "started again: $(held)"
note "== switched off"; set --es overlayHideBar Off; note "$(held)"; settings_app; bar b17-off
note "== Shizuku stops first"; set --es overlayHideBar Always; sleep 1; note "on: $(held)"; adb shell pkill -f FakeShizuku; sleep 1; set --es overlayHideBar Off; note "off, no Shizuku: $(held)"; fake; sleep 2; note "Shizuku back: $(held)"
note "== the setting"; set --es overlayStyle StatusBar; demo --es do page --es page FloatingLyrics; sleep 5; pic b18-page; adb shell input keyevent 4
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"; adb logcat -d -v time | grep -E "FATAL|AndroidRuntime|W/Shade" | tail -30
