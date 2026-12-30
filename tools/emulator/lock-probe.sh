#!/bin/bash
# What an accessibility service is told of the lock screen's windows, as it is and with Android's new one-window lock screen switched on.
. tools/emulator/lib.sh
exec > >(tee -a out/lock.txt) 2>&1
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin
sdkmanager --list 2>/dev/null | grep -E "system-images;android-(3[7-9]|CANARY|[A-Z])" | grep -E "x86_64" | cut -c1-110 > out/images.txt
adb logcat -G 16M; adb shell getprop ro.build.fingerprint
adb root; sleep 4; adb wait-for-device
adb shell aflags list 2>/dev/null | grep -iE "systemui" | grep -iE "scene|bouncer|keyguard|shade|blueprint" > out/flags-before.txt; wc -l out/flags-before.txt
power() { adb shell input keyevent 26; sleep ${1:-2}; }
round() {
  adb shell input keyevent 3; sleep 1; demo --es do song; demo --es do notes; sleep 1; demo --es do lockon; sleep 6
  adb logcat -c; note "$1: wake"; power 3; power 4; pic $1-wake; adb shell dumpsys accessibility | sed -n '/[Ww]indow/p' | cut -c1-400 | head -60 > out/$1-a11y.txt
  adb shell dumpsys window | grep -m1 mCurrentFocus
  note "$1: by the always-on display"; power 2; power 2; demo --es do aod --ez on true; sleep 3; power 10; pic $1-aod; adb shell input tap 324 620; sleep 0.4; pic $1-after1; sleep 3; pic $1-after2
  adb logcat -d -v time -s LockLog:I | cut -c1-900 > out/$1-log.txt; grep -E " -> " out/$1-log.txt | cut -c7-190
  demo --es do aod --ez on false; adb shell input keyevent 224; sleep 1; sw 540 2270 540 1300 180; sleep 5; adb shell input text 1234; adb shell input keyevent 66; sleep 4; pic $1-home
}
setup; small
adb shell svc power stayon true; adb shell locksettings set-pin 1234; adb shell settings put secure lock_screen_lock_after_timeout 0
round plain
for f in com.android.systemui.scene_container com.android.systemui.compose_bouncer com.android.systemui.keyguard_wm_state_refactor com.android.systemui.migrate_clocks_to_blueprint com.android.systemui.notification_avalanche_throttle_hun com.android.systemui.predictive_back_sysui; do echo "$f"; adb shell aflags enable $f 2>&1 | tail -1; adb shell device_config override systemui $f true 2>&1 | tail -1; done
adb reboot; sleep 10; adb wait-for-device; for i in $(seq 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 15
adb root; sleep 4; adb wait-for-device; adb shell aflags list 2>/dev/null | grep -iE "systemui" | grep -iE "scene|bouncer|keyguard|shade|blueprint" > out/flags-after.txt; diff out/flags-before.txt out/flags-after.txt
adb shell dumpsys statusbar | grep -iE "scene" | head -20
adb shell input keyevent 224; sleep 2; adb shell input keyevent 82; sleep 3; pic scene-first; adb shell input text 1234; adb shell input keyevent 66; sleep 8; pic scene-home
adb shell settings get secure enabled_accessibility_services
round scene
logs lock-log
