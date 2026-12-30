#!/bin/bash
# Android's own panel after its switch has been used, with and without the app.
. tools/emulator/lib.sh
NAME=${NAME:-toggle}
exec > >(tee -a out/$NAME.txt) 2>&1
stock() { adb shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus | grep -o "NotificationShade" || echo no; }
flag() { adb shell cmd statusbar send-disable-flag $1; }
ui() { adb shell dumpsys activity service com.android.systemui/.SystemUIService "$@" 2>/dev/null | tr -d '\r'; }
try() { # name
  N=$((N+1)); adb shell cmd statusbar expand-notifications; sleep 2; local a=$(stock); [ $a = no ] && pic t$N-notifications; adb shell cmd statusbar collapse; sleep 1
  adb shell cmd statusbar expand-settings; sleep 2; local b=$(stock); adb shell cmd statusbar collapse; sleep 1
  sw 700 20 700 1500 300; sleep 2; local c=$(stock); [ $c = no ] && pic t$N-pull; adb shell cmd statusbar collapse; sleep 1
  note "$1: notifications $a, tiles $b, a pull $c | $(adb shell dumpsys statusbar | tr -d '\r' | grep -m1 -o 'mDisabled1=0x[0-9a-f]*')"
  [ "$a$b$c" = NotificationShadeNotificationShadeNotificationShade ] || { ui | grep -i -A3 "disabled1\|panelsEnabled\|mExpandedVisible\|isShadeEnabled\|mTracking=\|mClosing=\|isFullyCollapsed\|mExpandedFraction\|legacyShadeExpansion" | head -60 > out/state-$(date +%s).txt; ui buffers | grep -i "disable\|shade" | tail -60 >> out/buffers.txt; }; }
setup; adb shell input keyevent 3; sleep 8; adb shell am force-stop $P
adb shell cmd statusbar help | grep -A12 disable-flag
