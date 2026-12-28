#!/bin/bash
export PATH=$PATH:$ANDROID_HOME/platform-tools
mkdir -p out; exec > out/cmds.txt 2>&1
adb() { timeout 60 $ANDROID_HOME/platform-tools/adb "$@"; }
s() { echo "\$ $*"; adb shell "$*" 2>&1 | head -${N:-12}; }
h() { echo; echo "######## $*"; }
curl -sSfL -o /tmp/a.apk https://github.com/Kingexplosion707/Spicy-Lyrics-Android-Extra/releases/download/v0.20.1-plus.231/spicy-lyrics-plus-v0.20.1-plus.231.apk; ls -la /tmp/a.apk
adb shell getprop ro.build.fingerprint; adb shell id
h install; adb install -r -g /tmp/a.apk | tail -1; APK=$(adb shell pm path com.behnoud.spicylyrics | head -1 | sed 's/package://' | tr -d '\r'); echo "$APK"
h wifi; s "cmd wifi status"; s "svc wifi disable; echo rc=\$?; sleep 3; settings get global wifi_on"; s "svc wifi enable; echo rc=\$?; sleep 6; settings get global wifi_on; cmd wifi status | head -4"
h data; s "settings get global mobile_data; settings list global | grep -i mobile_data; svc data disable; echo rc=\$?; sleep 2; settings list global | grep -i mobile_data; svc data enable; echo rc=\$?; sleep 2; settings list global | grep -i mobile_data"
h bluetooth; s "settings get global bluetooth_on; cmd bluetooth_manager enable; echo rc=\$?; sleep 3; settings get global bluetooth_on; cmd bluetooth_manager disable; echo rc=\$?; sleep 3; settings get global bluetooth_on"
h airplane; s "cmd connectivity airplane-mode enable; echo rc=\$?; sleep 1; settings get global airplane_mode_on; cmd connectivity airplane-mode disable; echo rc=\$?; sleep 1; settings get global airplane_mode_on"
h nfc; s "svc nfc enable; echo rc=\$?; sleep 3; dumpsys nfc | grep -i 'mState=' ; svc nfc disable; echo rc=\$?; sleep 3; dumpsys nfc | grep -i 'mState='"; N=60 s "cmd nfc help"; s "pm list features | grep -i nfc"
h datasaver; s "cmd netpolicy set restrict-background true; echo rc=\$?; cmd netpolicy get restrict-background; cmd netpolicy set restrict-background false; echo rc=\$?; cmd netpolicy get restrict-background"
h location; s "cmd location is-location-enabled; cmd location set-location-enabled false; echo rc=\$?; cmd location is-location-enabled; cmd location set-location-enabled true; echo rc=\$?; cmd location is-location-enabled"
h dnd; s "cmd notification set_dnd priority; echo rc=\$?; settings get global zen_mode; cmd notification set_dnd off; echo rc=\$?; settings get global zen_mode"; N=60 s "cmd notification help"
h audio; N=80 s "cmd audio help"; s "cmd audio set-ringer-mode VIBRATE; echo rc=\$?; settings get global mode_ringer; cmd audio set-ringer-mode SILENT; echo rc=\$?; settings get global mode_ringer; settings get global zen_mode; cmd audio set-ringer-mode NORMAL; echo rc=\$?; settings get global mode_ringer"
h uimode; s "cmd uimode night; cmd uimode night yes; echo rc=\$?; cmd uimode night no; echo rc=\$?"
for k in night_display_activated reduce_bright_colors_activated accessibility_display_inversion_enabled accessibility_display_daltonizer_enabled one_handed_mode_enabled odi_captions_enabled; do h $k; s "settings get secure $k; settings put secure $k 1; echo rc=\$?; sleep 1; settings get secure $k"; done
s "dumpsys color_display"; s "settings put secure night_display_activated 0; settings put secure reduce_bright_colors_activated 0; settings put secure accessibility_display_inversion_enabled 0; settings put secure accessibility_display_daltonizer_enabled 0; settings put secure one_handed_mode_enabled 0; settings put secure odi_captions_enabled 0"
h battery; s "cmd power set-mode 1; echo rc=\$?; sleep 1; settings get global low_power"; s "dumpsys battery unplug; sleep 1; cmd power set-mode 1; echo rc=\$?; sleep 1; settings get global low_power; cmd power set-mode 0; echo rc=\$?; settings get global low_power; dumpsys battery reset"
h sensors; N=80 s "dumpsys sensor_privacy"; s "cmd sensor_privacy enable 0 camera; echo rc=\$?; cmd sensor_privacy enable 0 microphone; echo rc=\$?"; N=120 s "dumpsys sensor_privacy"; s "cmd sensor_privacy disable 0 camera; echo rc=\$?"; N=120 s "dumpsys sensor_privacy"; s "cmd sensor_privacy disable 0 microphone; echo rc=\$?"; N=120 s "dumpsys sensor_privacy"; N=40 s "cmd sensor_privacy help"
h font; s "settings put system font_scale 1.15; sleep 2; settings get system font_scale; settings put system font_scale 1.0"
h tiles; N=80 s "cmd statusbar help"; T=com.behnoud.spicylyrics/$(adb shell dumpsys package com.behnoud.spicylyrics | grep -m1 -oE 'com\.behnoud\.spicylyrics/[A-Za-z0-9_.]*Tile[A-Za-z]*' | cut -d/ -f2); echo "tile $T"
s "cmd statusbar add-tile $T; echo rc=\$?; sleep 2; settings get secure sysui_qs_tiles"; N=200 s "dumpsys activity service com.android.systemui/.SystemUIService QSTileHost"; s "cmd statusbar click-tile $T; echo rc=\$?; sleep 2"; N=200 s "dumpsys activity service com.android.systemui/.SystemUIService QSTileHost"
N=20 s "dumpsys activity service com.android.systemui/.SystemUIService | grep -n -i 'State\\[' "
h hotspot; ap() { s "dumpsys wifi | grep -iE 'ApState|softap.*state|mWifiApState|Wifi AP' | head -8"; s "dumpsys activity broadcasts | grep -A6 'Sticky.*WIFI_AP_STATE\|WIFI_AP_STATE_CHANGED' | head -14"; N=20 s "dumpsys tethering | grep -A14 -E '^ *Tether state:'"; }
ap; hot() { s "CLASSPATH='$APK' exec app_process /system/bin --nice-name=spicy_hotspot com.tx24.spicyplayer.shade.system.HotspotCommand $1; echo rc=\$?"; }
hot on; sleep 4; ap; hot off; sleep 4; ap
N=80 s "cmd wifi help | grep -i -A3 'softap\|hotspot\|tether'"; N=60 s "cmd tethering help"; N=60 s "cmd connectivity help"
adb logcat -d | grep -iE "tether|softap|hostapd" | tail -60
