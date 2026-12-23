#!/bin/bash
# Real motion tracking in the emulator's virtual room. Informational: emulator hiccups do not block a release.
mkdir -p shots; A=com.ab0x.spatial; O=shots/ar.txt; : > $O
U=$(gh api "repos/google-ar/arcore-android-sdk/releases?per_page=30" --jq '[.[].assets[]|select(.name|test("emulator"))|.browser_download_url][0]' 2>>$O); echo "add-on: $U" >> $O
curl -fsSL -o ar.apk "$U" 2>>$O || { echo "no AR add-on" >> $O; exit 0; }
adb install -r app-release.apk >> $O 2>&1; adb install -r ar.apk >> $O 2>&1
for p in CAMERA RECORD_AUDIO; do adb shell pm grant $A android.permission.$p; done
adb shell settings put global hide_error_dialogs 1; adb shell cmd uimode night yes
adb shell dumpsys media.camera | grep -E "Camera ID|Device [0-9]+ maps|Number of camera" | head >> $O
M=$ANDROID_HOME/emulator/resources/macros; ls $M >> $O 2>&1
adb logcat -c
go() { adb shell am force-stop $A; adb shell am start -W -n $A/.MainActivity --es screen $1 --ei tab ${2:-0} >/dev/null; sleep 9; }
move() { adb emu automation stop >/dev/null 2>&1; adb emu automation play $M/$1 >> $O 2>&1; }
pic() { adb exec-out screencap -p > shots/ar_$1.png; }
S=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); W=${S%x*}; H=${S#*x}
tap() { adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
go DISTANCE; move Track_horizontal_plane; sleep 7; pic dist1; sleep 6; pic dist2; tap 370 145; sleep 2; pic dist_data
go MAP; move Track_horizontal_plane; sleep 5; tap 740 865; sleep 9; pic map1; tap 740 865; tap 250 865; sleep 1; move Track_vertical_plane; sleep 5; tap 250 865; sleep 5; tap 250 865; sleep 2; pic map2; tap 830 930; sleep 5; pic map_saved
tap 500 160; sleep 4; pic map_open
go DRAW; move Track_horizontal_plane; sleep 4; adb shell input swipe $((W/2)) $((H*848/1000)) $((W/2)) $((H*848/1000)) 7000; sleep 1; pic draw1; tap 830 930; sleep 4; pic draw_saved
adb logcat -d > full.txt; P=$(adb shell pidof $A); grep -nE "SpatialAR" full.txt | head -40 > shots/ar_log.txt; N=$(grep -n 'start failed' full.txt | head -1 | cut -d: -f1); [ -n "$N" ] && sed -n "$((N>160?N-160:1)),$((N+45))p" full.txt > shots/ar_first.txt; grep -E 'virtualscene|EmulatedCamera|Camera3|CameraService' full.txt | tail -40 > shots/ar_cam.txt
adb shell pidof $A >> $O || echo "app died" >> $O
exit 0
