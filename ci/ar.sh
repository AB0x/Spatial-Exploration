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
adb logcat -G 16M; adb logcat -c
adb shell wm size 540x1140; adb shell wm density 210; sleep 2
go() { adb shell am force-stop $A; adb shell am start -W -n $A/.MainActivity --es screen $1 --ei tab ${2:-0} >/dev/null; sleep 9; }
move() { adb emu automation stop >/dev/null 2>&1; adb emu automation play $M/$1 >> $O 2>&1; }
pic() { adb exec-out screencap -p > shots/ar_$1.png; }
W=540; H=1140
tap() { adb shell input tap $((W*$1/1000)) $((H*$2/1000)); }
go DISTANCE; sleep 6; for k in 1 2 3; do move Track_horizontal_plane; sleep 9; pic dist$k; done; tap 370 145; sleep 2; pic dist_data
go MAP; move Track_horizontal_plane; sleep 5; tap 740 865; sleep 9; pic map1; tap 740 865; tap 250 865; sleep 1; move Track_vertical_plane; sleep 5; tap 250 865; sleep 5; tap 250 865; sleep 2; pic map2; tap 830 930; sleep 5; pic map_saved
tap 500 160; sleep 4; pic map_open
go DRAW; move Track_horizontal_plane; sleep 4; adb shell input swipe $((W/2)) $((H*848/1000)) $((W/2)) $((H*848/1000)) 7000; sleep 1; pic draw1; tap 830 930; sleep 4; pic draw_saved
adb logcat -d > full.txt; grep -E 'SpatialAR|AndroidRuntime' full.txt | head -60 > shots/ar_log.txt; grep -E ' (native|third_party[^ ]*) *:' full.txt | grep -vE 'MTCC|Estimator option|Considering|config_helpers|phenotype' | sed -E 's/^.{18}//; s/[IWE]0000 00:00:[0-9.]+ +[0-9]+ //' | awk '{k=$0; gsub(/[0-9.]+/,"#",k); if (c[k]++<3) print} END{for (k in c) if (c[k]>20) print "COUNT", c[k], k}' | cut -c1-260 | head -600 > shots/ar_native.txt; grep -hE 'cpu|processor' /proc/cpuinfo | sort | uniq -c | tail -3 >> $O
adb shell pidof $A >> $O || echo "app died" >> $O
if [ -f hello.apk ]; then
  H=$(aapt2 dump packagename hello.apk 2>/dev/null || ls $ANDROID_HOME/build-tools/*/aapt2 | tail -1 | xargs -I{} {} dump packagename hello.apk); echo "control: $H" >> $O
  adb shell am force-stop $A; adb logcat -c; adb install -r hello.apk >> $O 2>&1; adb shell pm grant $H android.permission.CAMERA
  adb shell monkey -p $H -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
  for k in 1 2 3; do move Track_horizontal_plane; sleep 9; pic control$k; done
  adb logcat -d | grep -E ' (native|third_party[^ ]*) *:' | grep -vE 'MTCC|Estimator option|Considering|config_helpers|phenotype' | cut -c1-260 | tail -80 > shots/ar_control.txt
fi
exit 0
