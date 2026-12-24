#!/bin/bash
# Opens every screen on an emulator, photographs it, and fails if the app ever crashes.
mkdir -p shots; A=com.ab0x.spatial
adb install -r app-release.apk
for p in CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION NEARBY_WIFI_DEVICES BLUETOOTH_SCAN BLUETOOTH_ADVERTISE BLUETOOTH_CONNECT; do adb shell pm grant $A android.permission.$p; done
adb shell settings put global hide_error_dialogs 1
adb logcat -c
shot() { # name screen tab demo wait
  adb shell am force-stop $A; adb shell am start -W -n $A/.MainActivity --es screen "$2" --ei tab "$3" --ez demo "$4" >/dev/null; sleep "$5"
  adb exec-out screencap -p > "shots/$1.png"; adb shell pidof $A >/dev/null || echo "$1 died" >> shots/deaths.txt; }
adb shell cmd uimode night yes
shot home HOME 0 true 6; adb shell input swipe 500 1900 500 700 250; sleep 2; adb exec-out screencap -p > shots/home2.png
for s in PARTNER MOVEMENT WALL SPECTRUM RADIO; do for t in 0 1 2; do shot "${s}_$t" $s $t true 8; done; shot "low_$s" $s 0 true 7; adb shell input swipe 500 2000 500 500 250; sleep 2; adb exec-out screencap -p > "shots/low_$s.png"; done
for b in 1 2 4 5 6; do adb shell am force-stop $A; adb shell am start -W -n $A/.MainActivity --es screen SPECTRUM --ez demo true --ei sub $b >/dev/null; sleep 6; adb exec-out screencap -p > shots/band_$b.png; done
shot radios RADIOS 0 false 5
for s in PARTNER MOVEMENT WALL SPECTRUM RADIO; do shot "real_$s" $s 0 false 9; done
if [ "$ALL" = 1 ]; then
shot home HOME 0 true 6
for s in DISTANCE ALTITUDE TEMPERATURE METAL WIRE MATERIAL MAP DRAW; do
  shot "${s}_0" $s 0 true 7; shot "${s}_1" $s 1 true 7; shot "${s}_2" $s 2 true 4; done
shot captures CAPTURES 0 true 4; shot viewer CAPTURES 1 true 5; shot sensors SENSORS 0 true 5; shot sensor SENSORS 1 true 6; shot report REPORT 0 false 5
for s in HOME DISTANCE ALTITUDE TEMPERATURE METAL WIRE MATERIAL MAP DRAW SENSORS; do shot "real_$s" $s 0 false 6; done
fi
if [ "$ALL" = 1 ]; then
# Paths that need more than opening a screen: satellites, microphone, weather service
adb emu geo fix 46.7 24.7 620 >/dev/null; shot gps0 ALTITUDE 0 false 4; adb shell input tap 957 1478; for k in 1 2 3 4 5 6; do adb emu geo fix 46.7 24.7 620 >/dev/null; sleep 2; done; adb exec-out screencap -p > shots/gps.png
adb shell input swipe 500 1900 500 500 300; sleep 2; adb exec-out screencap -p > shots/gps2.png
shot listen0 MATERIAL 0 false 4; adb shell input tap 280 760; adb shell input tap 280 900; adb shell input tap 280 620; adb shell input tap 280 690; sleep 10; adb exec-out screencap -p > shots/listen.png
curl -s "https://api.open-meteo.com/v1/forecast?latitude=24.7&longitude=46.7&current=pressure_msl,temperature_2m" > shots/weather.txt
fi
adb shell cmd uimode night no
shot light_PARTNER PARTNER 0 true 6; shot light_SPECTRUM SPECTRUM 0 true 6; shot light_home HOME 0 true 6; shot light_METAL METAL 0 true 7; shot light_DRAW DRAW 0 true 6; shot light_ALTITUDE ALTITUDE 0 true 6; shot light_viewer CAPTURES 1 true 5
adb logcat -d -b crash > shots/crash.txt; adb logcat -d | grep -E "AndroidRuntime|$A" | tail -150 > shots/log.txt
if [ -s shots/deaths.txt ] || grep -q "$A" shots/crash.txt; then cat shots/crash.txt; exit 1; fi
