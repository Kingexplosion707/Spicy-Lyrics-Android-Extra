#!/bin/bash
# The whole feature against a stand-in for the microphone, where the truth is known to the millisecond.
. tools/emulator/lib.sh
exec > >(tee -a out/nearby.txt) 2>&1
adb logcat -G 8M
setup; pic 00-idle
adb shell pm grant $P android.permission.RECORD_AUDIO; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
for f in music/*; do put $f; done
T="Dance of the Sugar Plum Fairy"; A="Kevin MacLeod"
demo --es do lyrics --es title "'$T'" --es artist "'$A'" --ei len 119000
demo --es do lyrics --es title "'Vibe Ace'" --es artist "'$A'" --ei len 61000
demo --es do lyrics --es title "'Paper Lanterns'" --es artist "'Velvet Harbour'" --ei len 214000
demo --es do youtube --es title "'Vibe Ace'" --es artist "'$A'"
demo --es do fakeear; demo --es do watch
note "start in silence"; demo --es do start; sleep 9; pic 01-quiet; adb shell dumpsys activity services $P | grep -i -A12 NearbyService | grep -iE "foreground|types" | head -5
note "Sugar Plum starts at 12 s; Now Playing names it after 5 s; its audio comes from YouTube if it lets us"
demo --es do play --es file plum-room.raw --ei at 12000; sleep 5; np "$T by $A"; sleep 25; pic 02-by-youtube
dem > out/part1.txt
note "same again, with its audio already known"
demo --es do silence; demo --es do stop; sleep 2
demo --es do seed --es file plum.ogg --es title "'$T'" --es artist "'$A'"; sleep 4
demo --es do seed --es file vibe.ogg --es title "'Vibe Ace'" --es artist "'$A'"; sleep 3
demo --es do play --es file plum-room.raw --ei at 20000; demo --es do start; sleep 14; pic 03-remembered
note "following for 45 s"; sleep 30; pic 04-following; sleep 15
note "skips ahead: 90 s"; demo --es do play --es file plum-room.raw --ei at 90000; sleep 24; pic 05-after-skip
note "another song: Vibe Ace from 5 s"; demo --es do play --es file vibe-room.raw --ei at 5000; sleep 40; pic 06-other-song
note "music stops"; demo --es do silence; sleep 30; pic 07-stopped
note "music comes back"; demo --es do play --es file vibe-room.raw --ei at 20000; sleep 14; pic 08-back
note "a small tap correction: 0.6 s back"; adb logcat -d -s Demo:I | tail -1; demo --es do seek --ei to 36000; sleep 3
note "the phone plays its own"; demo --es do own; sleep 6; pic 09-own; demo --es do ownstop; sleep 14
note "made-up song, no audio anywhere"; demo --es do play --es file noise.raw --ei at 0; np "Paper Lanterns by Velvet Harbour"; sleep 30; pic 10-by-hand
demo --es do seek --ei to 50000; sleep 6; pic 11-tapped
note "pause and resume"; demo --es do pause; sleep 3; demo --es do resume; sleep 3
note "screen off and on"; adb shell svc power stayon false; adb shell input keyevent 26; sleep 8; adb shell input keyevent 26; adb shell wm dismiss-keyguard; sleep 8; adb shell svc power stayon true
adb shell cmd statusbar expand-notifications; sleep 3; pic 12-notification; adb shell cmd statusbar collapse; sleep 1
adb shell dumpsys notification --noredact | grep -A60 "pkg=$P " | grep -E "android.title|android.text=|actions=|\[[0-9]\]" | head -20
note "stop"; demo --es do stop; sleep 3; pic 13-off
dem > out/demo.txt; adb logcat -d -v time '*:E' | tail -200 > out/errors.txt
grep -E "says|seed|measure|record|ear " out/demo.txt | cut -c1-260
echo "crashes: $(grep -c 'FATAL EXCEPTION' out/errors.txt)"
