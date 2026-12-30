#!/bin/bash
# What Android's own lock screen looks like to an accessibility service, and what comes over it.
. tools/emulator/lib.sh
exec > >(tee -a out/keyguard.txt) 2>&1
w() { sleep ${2:-2}; timeout 30 adb shell uiautomator dump --windows /sdcard/w.xml > /dev/null 2>&1; adb pull /sdcard/w.xml out/w-$1.xml > /dev/null 2>&1; adb shell dumpsys window windows > out/win-$1.txt; pic $1; note "$1: $(focus)"; python3 - out/w-$1.xml <<'PY'
import sys,xml.etree.ElementTree as E
try: r=E.parse(sys.argv[1]).getroot()
except Exception as e: print("no dump",e); sys.exit()
for w in r.iter('window'):
    a=w.attrib; ids=sorted({n.get('resource-id','').split('/')[-1] for n in w.iter('node')}-{''})
    print('  ',a.get('type'),repr(a.get('title')),a.get('bounds'),'focused' if a.get('focused')=='true' else '', len(ids), ' '.join(ids)[:700])
PY
}
adb shell svc power stayon false; adb shell settings put system screen_off_timeout 600000
adb shell getprop ro.build.fingerprint
adb shell settings list secure | grep -iE "doze|lock|aod|ambient"
adb shell locksettings set-pin 1234
adb shell cmd notification post -t "Hello" tag1 "A test notification" > /dev/null
adb shell input keyevent 26; sleep 3; adb shell dumpsys display | grep -m3 -i "mScreenState\|mState=\|mGlobalDisplayState"; adb shell input keyevent 26
w lock 3
adb shell input keyevent 25; w volume 1
adb shell input keyevent --longpress 26; w power 2; adb shell input keyevent 4
sw 540 1900 540 600 200; w bouncer 2; adb shell input keyevent 4; sleep 2
sw 540 20 540 1300 300; w topswipe 2; adb shell input keyevent 4; sleep 2
adb shell cmd statusbar expand-settings; w qs 2; adb shell cmd statusbar collapse; w afterqs 2
adb emu gsm call 5551234; w ringing 5; adb emu gsm cancel 5551234; w afterring 3
adb shell am start -a android.media.action.STILL_IMAGE_CAMERA_SECURE; w camera 5; adb shell input keyevent 4; w aftercamera 2
adb shell am start -a com.android.phone.EmergencyDialer.DIAL; w emergency 4; adb shell input keyevent 4; sleep 1
adb shell settings put secure doze_always_on 1; adb shell settings put secure doze_enabled 1
adb shell input keyevent 26; sleep 5; adb shell dumpsys display | grep -m3 -i "mScreenState\|mGlobalDisplayState"; adb shell dumpsys power | grep -m2 -i wakefulness; w dozing 1
adb shell cmd fingerprint help; adb shell dumpsys fingerprint | head -40; adb shell dumpsys biometric | head -40; adb shell getprop | grep -i -E "finger|biom"
