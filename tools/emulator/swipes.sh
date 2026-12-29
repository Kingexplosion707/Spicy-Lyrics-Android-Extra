#!/bin/bash
. tools/emulator/lib.sh
exec > >(tee -a out/swipes.txt) 2>&1
sh1() { adb shell "$*" 2>/dev/null | tr -d '\r' | tail -1; }
fake() { adb shell pkill -f FakeShizuku; sleep 0.5; local apk=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); (adb_long shell "CLASSPATH=$apk exec app_process /system/bin com.tx24.spicyplayer.demo.FakeShizuku $*" >> out/fake.txt 2>&1 &); sleep 3; }
adb_long() { $ANDROID_HOME/platform-tools/adb "$@"; }
truth() { case $1 in
  Internet) sh1 settings get global wifi_on;; MobileData) sh1 settings get global mobile_data;; Bluetooth) sh1 settings get global bluetooth_on;;
  Airplane) sh1 settings get global airplane_mode_on;; DataSaver) sh1 "cmd netpolicy get restrict-background" | grep -c enabled;;
  Location) sh1 cmd location is-location-enabled | grep -c true;; DoNotDisturb) sh1 settings get global zen_mode;; DarkTheme) sh1 cmd uimode night | grep -c yes;;
  NightLight) sh1 settings get secure night_display_activated;; ExtraDim) sh1 settings get secure reduce_bright_colors_activated;; LiveCaption) sh1 settings get secure odi_captions_enabled;;
  ColorInversion) sh1 settings get secure accessibility_display_inversion_enabled;; ColorCorrection) sh1 settings get secure accessibility_display_daltonizer_enabled;; OneHanded) sh1 settings get secure one_handed_mode_enabled;;
  AutoRotate) sh1 settings get system accelerometer_rotation;; BatterySaver) sh1 settings get global low_power;;
  Hotspot) adb shell dumpsys tethering | grep -c "TetheredState";; Sound) sh1 settings get global mode_ringer;; FontSize) sh1 settings get system font_scale;; ScreenTimeout) sh1 settings get system screen_off_timeout;;
  CameraAccess) adb shell dumpsys sensor_privacy | tr -d '\n ' | grep -oc 'sensor=2toggles={toggle_type=1state_type=1';; MicAccess) adb shell dumpsys sensor_privacy | tr -d '\n ' | grep -oc 'sensor=1toggles={toggle_type=1state_type=1';; esac; }
face() { demo --es do faces; sleep 0.3; adb logcat -d -v raw -s Face:I | tail -1; }
top() { focus | grep -oE "Settings|control centre|Launcher|NexusLauncher" | head -1; }
one() { # id label [wait]
  demo --es do set --es shadeTiles "$1:W"; sleep 0.8
  local a=$(truth $1) fa="$(face "$2")"; tap "$2" 50 ${3:-2.5} > /dev/null || return
  local b=$(truth $1) fb="$(face "$2")"; local open=$(ours); local msg="$(nodes | grep -E 'needs|switch|Android|didn' | cut -d'|' -f4 | head -1)"
  tap "$2" 50 ${3:-2.5} > /dev/null; local c=$(truth $1) fc="$(face "$2")"
  note "$1: $a [$fa] -> $b [$fb] -> $c [$fc] $open $(top) $msg"; [ "$open" = OURS_OPEN ] || { adb shell input keyevent 3; sleep 1; pull; }
}
setup; adb shell pm revoke $P android.permission.WRITE_SECURE_SETTINGS; adb shell dumpsys battery unplug
demo --es do set --es shadeParts "Tiles,Notes,-Player,-Sliders" --ez shadeOn true; sleep 2; adb shell settings put secure enabled_accessibility_services $SVC; adb shell settings put secure accessibility_enabled 1
adb shell input keyevent 3; sleep 4; demo --es do state; adb logcat -d -s Demo | tail -1
note "== swipes"; closeit; adb shell pkill -f FakeShizuku; demo --es do set --es shadeTiles "Timer:W"
left() { adb shell dumpsys notification --noredact | grep -c "NotificationRecord.*$P"; }
for how in "200 900 60" "200 900 120" "900 200 60" "900 200 200" "200 900 700" "900 200 900"; do set -- $how; demo --es do many --ei n 4; sleep 1; pull; b=$(left); y=$(nodes | grep -m1 "Chat 1" | cut -d'|' -f2); y=$((y*100/Z)); sw $1 $y $2 $y $3; sleep 1.2; s=$(nodes | grep -c "Chat 1"); pic swipe-$1-$3; sleep 4.5; note "swipe $1 to $2 in $3 ms at $y: still shown $s, on the phone $b -> $(left)"; closeit; done
demo --es do many --ei n 4; sleep 1; pull; y=$(nodes | grep -m1 "Stays put" | cut -d'|' -f2); y=$((y*100/Z)); sw 200 $y 900 $y 100; sleep 1.5; note "one that can't go: $(nodes | grep "Stays put" | head -1)"
y=$(nodes | grep -m1 "Chat 2" | cut -d'|' -f2); y=$((y*100/Z)); sw 200 $y 900 $y 100; sleep 1; tap Undo 50 1.5; note "undone: $(nodes | grep "Chat 2" | head -1)"
for i in 1 2 3 4; do y=$(nodes | grep -m1 "Chat $i" | cut -d'|' -f2); [ -z "$y" ] && { note "no Chat $i"; continue; }; y=$((y*100/Z)); sw 900 $y 200 $y 70; [ $i = 2 ] && demo --es do notes; sleep 0.5; done; sleep 1; nodes | grep -c "Chat [1-4]\|Header"; pic swipe-all; sleep 5; note "all four gone: shown $(nodes | grep -c "Chat [1-4]\|4 chats"), on the phone $(adb shell dumpsys notification --noredact | grep -c "tag=null.*id=10[0-4]\|id=10[0-4] ")"
logs tiles-log; cat out/fake.txt | sort | uniq -c | sort -rn | head -20; adb logcat -d -s Shade | tail -30
