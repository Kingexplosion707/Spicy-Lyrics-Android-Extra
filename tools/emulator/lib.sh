export PATH=$PATH:$ANDROID_HOME/platform-tools
P=com.behnoud.spicylyrics.debug
SVC=$P/com.tx24.spicyplayer.shade.system.ShadeService
mkdir -p out
demo() { adb shell am broadcast -n $P/com.tx24.spicyplayer.demo.DemoReceiver "$@" > /dev/null; }
pic() { adb exec-out screencap -p > out/$1.png; }
ours() { adb shell dumpsys window windows | awk '/Window #/{w=$0} /mHasSurface=true/{if (w ~ /Spicy Lyrics control centre/) f=1} END{print f?"OURS_OPEN":"ours_closed"}'; }
focus() { adb shell dumpsys window | grep -m1 mCurrentFocus; }
note() { echo "[$(date +%T)] $*" | tee -a out/log.txt; }
# Coordinates are written for 1080 x 2400; Z is the screen's real width over that, in percent.
Z=100
sw() { adb shell input swipe $(($1*Z/100)) $(($2*Z/100)) $(($3*Z/100)) $(($4*Z/100)) ${5:-300}; }
small() { adb shell wm size 648x1440; adb shell wm density 252; Z=60; sleep 4; }
adb() { timeout 60 $ANDROID_HOME/platform-tools/adb "$@"; }
pull() { sw ${1:-800} 30 ${1:-800} 1500 ${2:-260}; sleep ${3:-1.6}; }
frames() { adb shell dumpsys gfxinfo $P | grep -E "Total frames|50th|90th|Slow UI|draw commands" | tr '\n' ';' | tr -s ' '; echo; }
closeit() { adb shell input keyevent 4; sleep 0.8; }
nodes() { demo --es do nodes; sleep 0.7; adb logcat -d -v raw -s Node:I | tac | awk '/^BEGIN/{exit} 1' | tac; }
# Taps the thing that says $1 (hold with $2=700).
tap() { local n; n=$(nodes | grep -m1 -F -- "$1"); if [ -z "$n" ]; then note "  NOT THERE: $1"; return 1; fi; IFS='|' read -r x y _ <<< "$n"; adb shell input swipe $x $y $x $y ${2:-50}; echo "  tapped '$n'"; sleep ${3:-1}; }
setup() {
  adb install -r -g app-debug.apk | tail -1
  adb shell cmd uimode night yes; adb shell settings put system screen_off_timeout 600000
  adb shell svc power stayon true
  adb shell pm grant $P android.permission.WRITE_SECURE_SETTINGS
  adb shell appops set $P WRITE_SETTINGS allow; adb shell appops set $P SYSTEM_ALERT_WINDOW allow
  adb shell cmd notification allow_listener $P/com.tx24.spicyplayer.playback.SessionAccessService
  adb shell cmd package compile -m speed -f $P | tail -1
  demo --es do set --ez introDone true; [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = 36 ] && demo --es do set --ez shadeCanvas false --es shadeStyle MaterialYou; adb shell settings put secure immersive_mode_confirmations confirmed
  adb shell am start -W -n $P/com.tx24.spicyplayer.MainActivity | grep -i time; sleep 25
  [ -n "$SCENE" ] && scene
}
# Android's lock screen drawn the new way, as on the Pixel's Android 17 beta.
scene() {
  adb root > /dev/null; sleep 4; timeout 60 adb wait-for-device
  adb shell aflags enable com.android.systemui.scene_container 2>&1 | tail -1
  adb reboot; sleep 10; timeout 100 adb wait-for-device; for i in $(seq 60); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 3; done; sleep 20
  adb shell input keyevent 82; adb shell am start -W -n $P/com.tx24.spicyplayer.MainActivity | grep -i time; sleep 15
  adb shell dumpsys activity service com.android.systemui/.SystemUIService | grep -iE "SceneContainerFlag|scene_window_root" | head -5
}
logs() { echo "taken away by Android: $(adb logcat -d | grep -c "InputManagerService.*transferTouch")"; adb logcat -d -v time | grep -E "Demo +|FATAL|ShadeLog|E/AndroidRuntime|E/.*spicy" | tail -150 > out/$1.txt; echo "crashes: $(grep -c 'FATAL EXCEPTION' out/$1.txt)"; grep Demo out/$1.txt | tail -40; }
