#!/bin/bash
# Two emulators side by side: do two phones running the app find each other over Bluetooth?
mkdir -p shots; A=com.ab0x.spatial; O=shots/pair.txt; : > $O
SDK=$ANDROID_HOME; AM=$(ls $SDK/cmdline-tools/*/bin/avdmanager | tail -1)
echo no | $AM create avd --force -n two -k "system-images;android-34;google_apis;x86_64" -d pixel_7 >> $O 2>&1
nohup $SDK/emulator/emulator -avd two -port 5556 -no-window -gpu swiftshader_indirect -noaudio -no-boot-anim -no-snapshot -memory 2560 > two.log 2>&1 &
timeout 420 adb -s emulator-5556 wait-for-device shell 'while [ -z "$(getprop sys.boot_completed)" ]; do sleep 2; done' || { echo "second emulator did not boot" >> $O; tail -20 two.log >> $O; }
sleep 15; adb devices >> $O
for d in emulator-5554 emulator-5556; do
  adb -s $d install -r app-release.apk >> $O 2>&1; adb -s $d shell settings put global hide_error_dialogs 1; adb -s $d shell cmd bluetooth_manager enable >> $O 2>&1; adb -s $d shell cmd uimode night yes >/dev/null
  for p in CAMERA RECORD_AUDIO ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION NEARBY_WIFI_DEVICES BLUETOOTH_SCAN BLUETOOTH_ADVERTISE BLUETOOTH_CONNECT; do adb -s $d shell pm grant $A android.permission.$p; done; done
sleep 5
both() { for d in emulator-5554 emulator-5556; do adb -s $d shell am force-stop $A; adb -s $d shell am start -W -n $A/.MainActivity --es screen $1 --ei tab $2 --ez rehearse $3 >/dev/null; done; }
pic() { for d in 5554 5556; do adb -s emulator-$d exec-out screencap -p > shots/pair_$1_$d.png; done; }
both PARTNER 0 false; sleep 20; pic find; both PARTNER 1 true; sleep 15; pic data; both SPECTRUM 0 false; sleep 12; pic spectrum
both PARTNER 0 false; adb -s emulator-5554 shell am force-stop $A; adb -s emulator-5554 shell am start -n $A/.MainActivity --es screen WALL >/dev/null; sleep 14; pic wall
# A pretend receiver on the host machine, heard through the network
python3 ci/fake_rtl.py > shots/rtl.txt 2>&1 & sleep 1
adb -s emulator-5554 shell am force-stop $A; adb -s emulator-5554 shell am start -n $A/.MainActivity --es screen RADIO --ez rehearse true >/dev/null; sleep 16; adb -s emulator-5554 exec-out screencap -p > shots/pair_rtl.png
adb -s emulator-5554 shell am force-stop $A; adb -s emulator-5554 shell am start -n $A/.MainActivity --es screen RADIO --ei tab 1 --ez rehearse true >/dev/null; sleep 10; adb -s emulator-5554 exec-out screencap -p > shots/pair_rtl2.png
# Live microphone paths
adb -s emulator-5554 shell am force-stop $A; adb -s emulator-5554 shell am start -n $A/.MainActivity --es screen MOVEMENT >/dev/null; sleep 5; adb -s emulator-5554 shell input tap 290 1670; sleep 8; adb -s emulator-5554 exec-out screencap -p > shots/pair_move.png
# Nothing may keep sounding once the app is left. Try it several times, since a slip here depends on timing.
for k in 1 2 3 4 5; do
  adb -s emulator-5554 shell am force-stop $A; adb -s emulator-5554 shell am start -W -n $A/.MainActivity --es screen MOVEMENT >/dev/null; sleep 4; adb -s emulator-5554 shell input tap 290 1670; sleep 4
  P=$(adb -s emulator-5554 shell pidof $A); D=$(adb -s emulator-5554 shell dumpsys audio | grep "state:started" | grep -c "/$P "); adb -s emulator-5554 shell input keyevent HOME; sleep 2
  L=$(adb -s emulator-5554 shell dumpsys audio | grep "state:started" | grep -c "/$P "); echo "try $k: sounding during $D, after leaving $L" >> $O; done
for d in 5554 5556; do adb -s emulator-$d logcat -d -b crash | grep -A25 "$A" > shots/crash_$d.txt; adb -s emulator-$d logcat -d | grep -iE "BtGatt|bt_stack.*adv|AndroidRuntime|spatial" | tail -60 > shots/log_$d.txt; done
grep -qE 'after leaving [1-9]' $O && exit 1
exit 0
