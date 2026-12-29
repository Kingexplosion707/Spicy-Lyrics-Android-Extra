#!/bin/bash
# A song placed by a tap: does the lyrics screen follow?
. tools/emulator/lib.sh
exec > >(tee -a out/tap.txt) 2>&1
adb logcat -G 8M
setup
adb shell pm grant $P android.permission.RECORD_AUDIO; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
for f in music/noise.raw; do put $f; done
demo --es do lyrics --es title "'Paper Lanterns'" --es artist "'Velvet Harbour'" --ei len 214000
demo --es do fakeear; demo --es do watch; demo --es do play --es file noise.raw --ei at 0
note "fresh"; demo --es do start; sleep 6; np "Paper Lanterns by Velvet Harbour"; sleep 16; pic 40-unplaced
note "seek 50 s"; demo --es do seek --ei to 50000; sleep 3; pic 41-3s; sleep 4; pic 42-7s
note "seek 100 s"; demo --es do seek --ei to 100000; sleep 4; pic 43-100
note "touch"; adb shell input tap 540 1500; sleep 3; pic 44-touched
adb shell dumpsys media_session | grep -A25 "Sessions Stack" | cut -c1-200
adb logcat -d -v time --pid=$(adb shell pidof $P | tr -d '\r') > out/tap-all.txt; grep -E "SpicySync|says|SNAP|SyncTrace" out/tap-all.txt | cut -c1-260
