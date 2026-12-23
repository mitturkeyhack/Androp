set -u
APK="$1"; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p $OUT; R="$(type -P adb)"; adb(){ timeout 45 "$R" "$@"; }
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done; sleep 45; adb install -r "$APK"
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher
for p in BLUETOOTH_SCAN BLUETOOTH_ADVERTISE BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES POST_NOTIFICATIONS READ_MEDIA_IMAGES READ_MEDIA_VIDEO; do adb shell pm grant $PKG android.permission.$p; done
demo(){ adb shell am start -n $PKG/.MainActivity --es androp_demo $1 >/dev/null 2>&1; }
demo inbox; sleep 20; for n in 1 2 3; do adb shell input keyevent BACK; sleep 1; done
for t in 1 2 3 4; do demo inbox; sleep 4; demo near-$VARYANT; sleep 14; adb exec-out screencap -p > $OUT/$t.png; [ "$(adb shell echo ok | tr -d '\r')" = ok ] && echo "CANLI $t" >> $OUT/steps.txt || { echo "OLDU $t" >> $OUT/steps.txt; break; }; adb shell am force-stop $PKG; done
sudo dmesg | grep -iE "segf|trap|oom|kill|emulator|qemu" | tail -8 >> $OUT/steps.txt; ls -la /tmp/android-runner >> $OUT/steps.txt 2>&1; free -m >> $OUT/steps.txt; exit 0
