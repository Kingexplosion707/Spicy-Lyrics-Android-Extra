#!/bin/bash
. tools/emulator/lib.sh
exec > >(tee -a out/tiles.txt) 2>&1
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
face() { nodes | grep -m1 -F "|$1" | cut -d'|' -f4; }
top() { focus | grep -oE "Settings|control centre|Launcher|NexusLauncher" | head -1; }
one() { # id label [wait]
  demo --es do set --es shadeTiles "$1:W"; sleep 0.8
  local a=$(truth $1) fa="$(face "$2")"; tap "$2" 50 ${3:-2.5} > /dev/null || return
  local b=$(truth $1) fb="$(face "$2")"; local open=$(ours); local msg="$(nodes | grep -E 'needs|switch|Android|didn' | cut -d'|' -f4 | head -1)"
  tap "$2" 50 ${3:-2.5} > /dev/null; local c=$(truth $1) fc="$(face "$2")"
  note "$1: $a [$fa] -> $b [$fb] -> $c [$fc] $open $(top) $msg"; [ "$open" = OURS_OPEN ] || { adb shell input keyevent 3; sleep 1; pull; }
}
setup; adb shell pm revoke $P android.permission.WRITE_SECURE_SETTINGS; adb shell dumpsys battery unplug
demo --es do set --es shadeParts "Tiles:1,Notes:1,Player:0,Sliders:0" ; adb shell settings put secure enabled_accessibility_services $SVC; adb shell settings put secure accessibility_enabled 1; demo --es do set --ez shadeOn true
adb shell input keyevent 3; sleep 4
note "== Shizuku not running"; pull; demo --es do set --es shadeTiles "Hotspot:W"; sleep 1; tap Hotspot 50 1; nodes | grep -i shizuku; ours; pic t1-none; closeit
note "== running, not allowed"; fake ask; pull; tap Hotspot 50 1; nodes | grep -i -E "shizuku|allow"; pic t2-ask; tap "Allow" 50 5; note "hotspot now $(truth Hotspot), panel $(ours)"; pull; note "face [$(face Hotspot)]"; tap Hotspot 50 4 ; note "hotspot off again $(truth Hotspot)"
note "== allowed, with the helper"
one Hotspot Hotspot 5
for t in "Internet|Wi-Fi" "MobileData|Mobile data" "Bluetooth|Bluetooth" "Airplane|Airplane mode" "DataSaver|Data Saver" "Location|Location" "DoNotDisturb|Do Not Disturb" "DarkTheme|Dark theme" "NightLight|Night Light" "ExtraDim|Extra dim" "LiveCaption|Live Caption" "ColorInversion|Colour inversion" "ColorCorrection|Colour correction" "OneHanded|One-handed" "AutoRotate|Auto-rotate" "BatterySaver|Battery Saver" "CameraAccess|Camera access" "MicAccess|Mic access" "Sound|Sound" "FontSize|Text size" "ScreenTimeout|Screen timeout"; do one "${t%%|*}" "${t#*|}" 4; done
adb shell settings put system font_scale 1.0
note "== switched somewhere else while it's open"
other() { demo --es do set --es shadeTiles "$1:W"; sleep 1.5; local a="$(face "$2")"; adb shell "$3"; sleep ${5:-3}; local b="$(face "$2")"; adb shell "$4"; sleep ${5:-3}; note "$1 [$a] -> [$b] -> [$(face "$2")]"; }
other Internet Wi-Fi "svc wifi disable" "svc wifi enable" 5; other Bluetooth Bluetooth "cmd bluetooth_manager disable" "cmd bluetooth_manager enable" 4; other DoNotDisturb "Do Not Disturb" "cmd notification set_dnd priority" "cmd notification set_dnd off"
other NightLight "Night Light" "settings put secure night_display_activated 1" "settings put secure night_display_activated 0"; other Location Location "cmd location set-location-enabled false" "cmd location set-location-enabled true"; other DataSaver "Data Saver" "cmd netpolicy set restrict-background true" "cmd netpolicy set restrict-background false"
other BatterySaver "Battery Saver" "cmd power set-mode 1" "cmd power set-mode 0"; other Airplane "Airplane mode" "cmd connectivity airplane-mode enable" "cmd connectivity airplane-mode disable"; other LiveCaption "Live Caption" "settings put secure odi_captions_enabled 1" "settings put secure odi_captions_enabled 0"; other ExtraDim "Extra dim" "settings put secure reduce_bright_colors_activated 1" "settings put secure reduce_bright_colors_activated 0"; other OneHanded "One-handed" "settings put secure one_handed_mode_enabled 1" "settings put secure one_handed_mode_enabled 0"
A=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r'); H="CLASSPATH=$A app_process /system/bin com.tx24.spicyplayer.shade.system.HotspotCommand"
other Hotspot Hotspot "$H on" "$H off" 4
pic t3
note "== another app's tile"; G=$(adb shell cmd package query-services --brief -a android.service.quicksettings.action.QS_TILE | tr -d ' \r' | grep / | grep -v spicylyrics | head -3); echo "$G"
note "== without the helper"; closeit; fake nohelper; pull; sleep 6; one Hotspot Hotspot 8; one Airplane "Airplane mode" 5; one Internet Wi-Fi 6
note "== battery saver while charging"; adb shell dumpsys battery set ac 1; demo --es do set --es shadeTiles "BatterySaver:W"; sleep 1; tap "Battery Saver" 50 1; nodes | grep -i charg; adb shell dumpsys battery reset
note "== swipes"; closeit; adb shell pkill -f FakeShizuku; demo --es do set --es shadeTiles "Timer:W"
left() { adb shell dumpsys notification --noredact | grep -c "NotificationRecord.*$P"; }
for how in "200 900 60" "200 900 120" "900 200 60" "900 200 200" "200 900 700" "900 200 900"; do set -- $how; demo --es do many --ei n 4; sleep 1; pull; b=$(left); y=$(nodes | grep -m1 "Chat 1" | cut -d'|' -f2); y=$((y*100/Z)); sw $1 $y $2 $y $3; sleep 1.2; s=$(nodes | grep -c "Chat 1"); pic swipe-$1-$3; sleep 4.5; note "swipe $1 to $2 in $3 ms at $y: still shown $s, on the phone $b -> $(left)"; closeit; done
demo --es do many --ei n 4; sleep 1; pull; y=$(nodes | grep -m1 "Stays put" | cut -d'|' -f2); y=$((y*100/Z)); sw 200 $y 900 $y 100; sleep 1.5; note "one that can't go: $(nodes | grep "Stays put" | head -1)"
y=$(nodes | grep -m1 "Chat 2" | cut -d'|' -f2); y=$((y*100/Z)); sw 200 $y 900 $y 100; sleep 1; tap Undo 50 1.5; note "undone: $(nodes | grep "Chat 2" | head -1)"
for i in 1 2 3 4; do y=$(nodes | grep -m1 "Chat $i" | cut -d'|' -f2); [ -z "$y" ] && { note "no Chat $i"; continue; }; y=$((y*100/Z)); sw 900 $y 200 $y 70; [ $i = 2 ] && demo --es do notes; sleep 0.5; done; sleep 1; nodes | grep -c "Chat [1-4]\|Header"; pic swipe-all; sleep 5; note "all four gone: shown $(nodes | grep -c "Chat [1-4]\|4 chats"), on the phone $(adb shell dumpsys notification --noredact | grep -c "tag=null.*id=10[0-4]\|id=10[0-4] ")"
logs tiles-log; cat out/fake.txt | sort | uniq -c | sort -rn | head -20; adb logcat -d -s Shade | tail -30
