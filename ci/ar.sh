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
go DISTANCE; for k in 1 2; do move Track_horizontal_plane; sleep 9; done; pic dist
# Rehearsal: a known path through the real marking, drawing, saving and rendering code
reh() { adb shell am force-stop $A; adb shell am start -W -n $A/.MainActivity --es screen $1 --ez rehearse true >/dev/null; sleep 9; }
reh DISTANCE; pic re_dist
reh MAP; for k in 1 2 3 4; do tap 250 865; sleep 2.6; done; pic re_map; tap 830 930; sleep 5; pic re_map_list; tap 500 220; sleep 4; pic re_map_open
reh DRAW; adb shell input swipe 270 965 270 965 8000; sleep 1; pic re_draw; tap 620 625; adb shell input swipe 270 965 270 965 3000; sleep 1; pic re_draw2; tap 830 930; sleep 5; pic re_draw_list; tap 500 220; sleep 4; pic re_draw_open; tap 870 65; sleep 4; pic re_export
adb logcat -d > full.txt; grep -E 'SpatialAR|AndroidRuntime' full.txt | head -60 > shots/ar_log.txt; grep -E ' (native|third_party[^ ]*) *:' full.txt | grep -vE 'MTCC|Estimator option|Considering|config_helpers|phenotype' | sed -E 's/^.{18}//; s/[IWE]0000 00:00:[0-9.]+ +[0-9]+ //' | awk '{k=$0; gsub(/[0-9.]+/,"#",k); if (c[k]++<3) print} END{for (k in c) if (c[k]>20) print "COUNT", c[k], k}' | cut -c1-260 | head -600 > shots/ar_native.txt; grep -hE 'cpu|processor' /proc/cpuinfo | sort | uniq -c | tail -3 >> $O
adb shell pidof $A >> $O || echo "app died" >> $O
if [ -f hello.apk ]; then
  H=com.google.ar.core.examples.kotlin.helloar
  adb shell am force-stop $A; adb logcat -c; adb install -r hello.apk >> $O 2>&1; adb shell pm grant $H android.permission.CAMERA
  adb shell monkey -p $H -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
  for k in 1 2 3; do move Track_horizontal_plane; sleep 9; pic control$k; done
  adb logcat -d | grep -E ' (native|third_party[^ ]*) *:' | grep -vE 'MTCC|Estimator option|Considering|config_helpers|phenotype' | cut -c1-260 | tail -80 > shots/ar_control.txt
fi
exit 0
