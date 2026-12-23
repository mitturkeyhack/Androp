#!/usr/bin/env bash
# Kablo denemesi uygulaması: ekranlar ve soket üzerinden uçtan uca aktarım (emülatörde USB yoktur).
set -u
APK=kablo/build/outputs/apk/debug/kablo-debug.apk; PKG=com.erkamyazilim.androp.kablo; OUT=ci-out; mkdir -p "$OUT"
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done; sleep 60; adb install -r $APK > "$OUT/install.txt" 2>&1; adb logcat -c
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher
s(){ sleep "$2"; adb exec-out screencap -p > "$OUT/$1.png"; }
adb shell am start -n $PKG/.MainActivity >/dev/null; s 01-bekle 8; adb shell am force-stop $PKG
( adb shell screenrecord --time-limit 26 /sdcard/k.mp4 ) & sleep 1; adb shell am start -n $PKG/.MainActivity --es gosteri fazlar >/dev/null; wait; adb pull /sdcard/k.mp4 "$OUT/fazlar.mp4" >/dev/null; s 02-bitti 2; adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es gosteri aktarim >/dev/null; for i in 1 2 3 4 5 6; do s 03-aktarim-$i 5; done
for n in $(seq 40); do adb shell ls /sdcard/Android/data/$PKG/files/kablo.txt >/dev/null 2>&1 && break; sleep 4; done; adb shell cat /sdcard/Android/data/$PKG/files/kablo.txt | tr -d '\r' > "$OUT/kablo.txt"; s 04-sonuc 3
adb shell input keyevent HOME; sleep 2; adb shell am start -n $PKG/.MainActivity >/dev/null; s 05-geri 3
adb logcat -d -v time > "$OUT/logcat.txt"; adb logcat -d -b crash > "$OUT/crash.txt"; echo "ÇÖKME $(grep -c FATAL "$OUT/logcat.txt")" > "$OUT/steps.txt"
