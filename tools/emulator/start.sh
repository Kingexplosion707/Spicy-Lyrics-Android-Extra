#!/bin/bash
# Starts an emulator with the given system image and waits until it is up.
export PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator
export ANDROID_AVD_HOME=$HOME/.android/avd
mkdir -p "$ANDROID_AVD_HOME"
# The package list sometimes doesn't load: again then.
for t in 1 2 3; do
  yes 2>/dev/null | sdkmanager --install "emulator" "platform-tools" "$1" 2>&1 | grep -v '\[=\|^$' | tail -5
  [ -d "$ANDROID_HOME/$(echo "$1" | tr ';' '/')" ] && break; sleep 10
done
echo no | avdmanager create avd -f -n look -k "$1" -d pixel_7 2>&1 | tail -3
emulator -accel-check; emulator -list-avds
GPU=swiftshader_indirect; case "$1" in *android-36*) GPU=swangle_indirect;; esac
nohup emulator -avd look -no-window ${AUDIO:--no-audio} -no-boot-anim -no-snapshot -no-metrics -gpu $GPU -memory 4096 -cores 4 > emulator.log 2>&1 &
for i in $(seq 1 100); do
  [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  pgrep -f qemu-system > /dev/null || { [ $i -gt 5 ] && { echo "The emulator ended:"; cat emulator.log; exit 1; }; }
  sleep 3
done
tail -5 emulator.log
adb shell getprop ro.build.version.sdk
adb shell input keyevent 82
sleep 5
