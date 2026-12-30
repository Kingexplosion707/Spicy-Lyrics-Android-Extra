#!/bin/bash
# What takes a live update's chip off Android's status bar.
. tools/emulator/lib.sh
exec > >(tee -a out/chips.txt) 2>&1
probe() { local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); adb shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.ChipProbe $*"; }
bar() { adb exec-out screencap -p > /tmp/b.png; python3 - "$1" <<'PY' || cp /tmp/b.png out/$1.png
import sys
from PIL import Image
im=Image.open('/tmp/b.png').convert('RGB'); im.crop((0,0,im.width,170)).save('out/%s.png'%sys.argv[1])
PY
}
flags() { adb shell dumpsys notification --noredact | tr -d '\r' | grep -A12 "pkg=$P.*id=70\|NotificationRecord.*$P.*id=70" | grep -m3 -i "flags=\|promot"; }
say() { bar "$1"; note "$1 | op: $(adb shell cmd appops get $P POST_PROMOTED_NOTIFICATIONS | tr '\n\r' '  ') | $(flags | tr '\n' ' ' | cut -c1-220)"; }
pip install -q pillow 2>/dev/null
setup; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
UIDN=$(adb shell pm list packages -U $P | grep -o 'uid:[0-9]*' | head -1 | cut -d: -f2); note "uid $UIDN"
probe list
adb shell am start -n $P/com.tx24.spicyplayer.demo.FullScreen > /dev/null; adb shell input keyevent 3; sleep 2
say c0-none
demo --es do live; sleep 3; say c1-live
demo --es do live --es text "5 min"; sleep 3; say c2-text; demo --es do live; sleep 2
note "== the app op, by package"; adb shell cmd appops set $P POST_PROMOTED_NOTIFICATIONS ignore; sleep 2; say c3-op; demo --es do live; sleep 3; say c4-op-reposted
adb shell cmd appops set $P POST_PROMOTED_NOTIFICATIONS default; sleep 2; say c5-back; demo --es do live; sleep 3; say c6-back-reposted
note "== the app op, by uid"; adb shell cmd appops set --uid $P POST_PROMOTED_NOTIFICATIONS ignore; sleep 2; say c7-uid; demo --es do live; sleep 3; say c8-uid-reposted
adb shell cmd appops set --uid $P POST_PROMOTED_NOTIFICATIONS default; sleep 2; demo --es do live; sleep 3; say c9-uid-back
note "== Android's own switch"; probe canBePromoted $P; probe appCanBePromoted $P $UIDN; probe setCanBePromoted $P $UIDN false true; sleep 2; say c10-switch; demo --es do live; sleep 3; say c11-switch-reposted; probe appCanBePromoted $P $UIDN
probe setCanBePromoted $P $UIDN true true; sleep 2; say c12-switch-back; demo --es do live; sleep 3; say c13-switch-back-reposted
adb shell cmd appops get $P; adb shell dumpsys notification --noredact | tr -d '\r' | grep -i promot | head -20
adb shell cmd notification 2>&1 | grep -i -B1 -A2 "promot\|live\|chip"; adb shell cmd statusbar 2>&1 | grep -i "chip\|promot\|flag"
adb shell settings list secure | grep -i "promot\|chip\|live"; adb shell settings list global | grep -i "promot\|chip\|live"
pic c14-full; adb shell cmd statusbar expand-notifications; sleep 2; pic c15-shade
echo "crashes: $(adb logcat -d | grep -c 'FATAL EXCEPTION')"; adb logcat -d -v time | grep -E "Demo|FATAL" | tail
