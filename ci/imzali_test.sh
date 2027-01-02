#!/usr/bin/env bash
# İmzalı APK: 2.1.0 üstüne kur, aç, ayakta mı bak.
PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p $OUT; adb wait-for-device; sleep 25
for v in 2.1.0 2.3.0-deneme9 2.3.0-deneme10; do
  curl -sfL -o /tmp/$v.apk "https://github.com/mitturkeyhack/Androp/raw/yayin/apk/Androp-$v.apk"
  r=$(adb install -r -g /tmp/$v.apk 2>&1 | tail -1); adb logcat -c
  adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 20; adb exec-out screencap -p > $OUT/$v.png
  for i in 1 2 3; do adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 6; done
  adb logcat -d -v time > $OUT/logcat-$v.txt
  echo "İMZALI $v: $r | pid=$(adb shell pidof $PKG | tr -d '\r') | sürüm=$(adb shell dumpsys package $PKG | grep -m1 versionName | tr -d ' \r') | çökme=$(grep -cE 'FATAL EXCEPTION|ANR in com.erkam' $OUT/logcat-$v.txt)" >> $OUT/steps.txt
done
cp $OUT/logcat-2.3.0-deneme10.txt $OUT/logcat.txt
