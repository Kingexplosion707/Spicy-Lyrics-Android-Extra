#!/bin/bash
# The real microphone path: the runner's sound server plays into the emulator's microphone.
. tools/emulator/lib.sh
exec > >(tee -a out/mic.txt) 2>&1
adb logcat -G 8M
setup
adb shell pm grant $P android.permission.RECORD_AUDIO; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
for f in music/*; do put $f; done
T="Dance of the Sugar Plum Fairy"; A="Kevin MacLeod"
demo --es do lyrics --es title "'$T'" --es artist "'$A'" --ei len 119000
demo --es do seed --es file plum.ogg --es title "'$T'" --es artist "'$A'"; seeded 1
pactl list short sources; pactl list short source-outputs
note "playing"; paplay --device=room music/plum-room.wav & demo --es do truth --ei at 0; demo --es do watch
demo --es do mic; sleep 1; pactl list short source-outputs; sleep 6; adb shell am force-stop $P; adb shell am start -W -n $P/com.tx24.spicyplayer.MainActivity > /dev/null; sleep 5
kill %1; sleep 1; paplay --device=room music/plum-room.wav & demo --es do truth --ei at 0; demo --es do watch; demo --es do start; sleep 20; pic 20-mic; sleep 40; pic 21-mic
adb shell dumpsys audio | grep -A12 -i "RecordActivityMonitor" | head -20
note "settings page"; demo --es do page; sleep 5; pic 22-settings; adb shell input swipe 540 1800 540 500 300; sleep 2; pic 23-settings
dem > out/mic-demo.txt; grep -E "mic|says|seed|off=" out/mic-demo.txt | cut -c1-240 | head -90
note "Android's own recognizer, asked as the shell"; APK=$(adb shell pm path $P | head -1 | sed 's/package://' | tr -d '\r')
adb shell "CLASSPATH=$APK app_process /system/bin com.tx24.spicyplayer.nearby.MusicRecognitionCommand"
adb logcat -d -v time '*:E' | tail -100 > out/mic-errors.txt; echo "crashes: $(grep -c 'FATAL EXCEPTION' out/mic-errors.txt)"
