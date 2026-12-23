#!/bin/bash
# Opens every screen on an emulator, photographs it, and fails if the app ever crashes.
mkdir -p shots; A=com.ab0x.spatial
adb install -r app-release.apk
for p in CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm grant $A android.permission.$p; done
adb shell settings put global hide_error_dialogs 1
adb logcat -c
shot() { # name screen tab demo wait
  adb shell am force-stop $A; adb shell am start -W -n $A/.MainActivity --es screen "$2" --ei tab "$3" --ez demo "$4" >/dev/null; sleep "$5"
  adb exec-out screencap -p > "shots/$1.png"; adb shell pidof $A >/dev/null || echo "$1 died" >> shots/deaths.txt; }
adb shell cmd uimode night yes
shot home HOME 0 true 6
for s in DISTANCE ALTITUDE TEMPERATURE METAL WIRE MATERIAL MAP DRAW; do
  shot "${s}_0" $s 0 true 7; shot "${s}_1" $s 1 true 7; shot "${s}_2" $s 2 true 4; done
shot captures CAPTURES 0 true 4; shot viewer CAPTURES 1 true 5; shot sensors SENSORS 0 true 5; shot sensor SENSORS 1 true 6; shot report REPORT 0 false 5
for s in HOME DISTANCE ALTITUDE TEMPERATURE METAL WIRE MATERIAL MAP DRAW SENSORS; do shot "real_$s" $s 0 false 6; done
adb shell cmd uimode night no
shot light_home HOME 0 true 6; shot light_METAL METAL 0 true 7; shot light_DRAW DRAW 0 true 6; shot light_ALTITUDE ALTITUDE 0 true 6; shot light_viewer CAPTURES 1 true 5
adb shell cmd uimode night yes; bash ci/ar.sh
adb logcat -d -b crash > shots/crash.txt; adb logcat -d | grep -E "AndroidRuntime|$A" | tail -150 > shots/log.txt
if [ -s shots/deaths.txt ] || grep -q "$A" shots/crash.txt; then cat shots/crash.txt; exit 1; fi
