#!/usr/bin/env bash
# İki emülatör, gerçek Nearby + Wi-Fi Direct.
set -u; APK=$1; T=${2:-}; [ "$T" = -ag ] && T=""; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p $OUT; S=$ANDROID_HOME; export PATH=$S/emulator:$S/platform-tools:$S/cmdline-tools/latest/bin:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p $ANDROID_AVD_HOME
emulator -version | head -2 > $OUT/steps.txt; IMG="system-images;android-36;google_apis;x86_64"
for n in 1 2; do echo no | avdmanager create avd -f -n c$n -k "$IMG" -d pixel_6 2>&1 | tail -2 >> $OUT/steps.txt; done
A=emulator-5554; B=emulator-5556
for n in 1 2; do emulator -avd c$n -port $((5552+2*n)) -no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim -memory 3072 -cores 2 -partition-size 6000 > $OUT/emu$n.txt 2>&1 & sleep 20; done
for d in $A $B; do timeout 240 adb -s $d wait-for-device || { echo "AÇILMADI $d" >> $OUT/steps.txt; tail -20 $OUT/emu*.txt >> $OUT/steps.txt; exit 1; }; for i in $(seq 100); do [ "$(adb -s $d shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 4; done; done; sleep 110
for d in $A $B; do
  Q=$APK; { [ "$T" = -karma1 ] && [ $d = $B ]; } || { [ "$T" = -karma2 ] && [ $d = $A ]; } && Q=eski.apk
  adb -s $d install -r -g $Q 2>&1 | tail -1 >> $OUT/steps.txt
  adb -s $d shell settings put global window_animation_scale 0; adb -s $d shell svc wifi enable; adb -s $d shell svc bluetooth enable; adb -s $d shell cmd location set-location-enabled true
  echo "$d gms=$(adb -s $d shell dumpsys package com.google.android.gms | grep -m1 versionName | tr -d ' \r') direct=$(adb -s $d shell pm list features | grep -c wifi.direct) bt=$(adb -s $d shell settings get global bluetooth_on | tr -d '\r') ip=$(adb -s $d shell ip -4 addr show wlan0 | grep -o 'inet [0-9.]*')" >> $OUT/steps.txt
  adb -s $d shell logcat -G 8M; adb -s $d logcat -c
done
go(){ adb -s $1 shell am start -n $PKG/.MainActivity --es androp_demo $2 >/dev/null 2>&1; }
son(){ for i in $(seq $3); do adb -s $1 logcat -d -s CIFT:I | grep -q "$2 BİTTİ" && return; sleep 5; done; echo "SÜRE BİTTİ $2" >> $OUT/steps.txt; }
yaz(){ for d in $A $B; do echo "-- $1 $d" >> $OUT/steps.txt; adb -s $d logcat -d -v time -s CIFT:I | grep CIFT | sed 's/I\/CIFT[^:]*: //' >> $OUT/steps.txt; adb -s $d logcat -d -v time > $OUT/log-$1-$d.txt; adb -s $d shell dumpsys notification --noredact > $OUT/bildirim-$1-$d.txt; done; }
if [ "$T" = p2p ]; then go $B pair-p2p-join; sleep 4; go $A pair-p2p-own; son $B pair-p2p-join 60; yaz p2p; exit 0; fi
go $B pair-take$T; sleep 8; go $A pair-send$T
# Her turda, aktarım başlar başlamaz gönderen ve alan uygulamadan çıkıp geri döner.
( for r in 0 2 3 4; do for i in $(seq 200); do adb -s $A logcat -d -s CIFT:I | grep -q "tur $r" && break; sleep 3; done
  for i in $(seq 200); do adb -s $A logcat -d -s CIFT:I | sed -n "/tur $r/,\$p" | grep -q "durum Active" && break; sleep 1; done
  # Zorlama: ortak ağda 2. ve 3. turda Wi-Fi aktarımın ortasında kapanıp açılır.
  if [ -z "$T" ] && [ $r -ge 3 ]; then sleep 8; echo "Wi-Fi kesildi tur $r" >> $OUT/steps.txt; adb -s $B shell svc wifi disable; sleep 6; adb -s $B shell svc wifi enable; continue; fi
  for d in $A $B $A; do sleep 3; adb -s $d shell input keyevent KEYCODE_HOME; sleep 4; adb -s $d shell am start -n $PKG/.MainActivity >/dev/null 2>&1; done; done ) & H=$!
# Onay beklerken ana ekrana dönülür: 5. turda gönderen, 6. turda alan. O tur bitene dek geri gelinmez.
( for r in 5 6; do [ $r = 5 ] && d=$A || d=$B
  for i in $(seq 900); do adb -s $A logcat -d -s CIFT:I | sed -n "/tur $r/,\$p" | grep -q "durum Waiting" && break; sleep 2; done
  sleep 3; adb -s $d shell input keyevent KEYCODE_HOME; echo "Onay beklerken çıkıldı tur $r" >> $OUT/steps.txt; sleep 20
  echo "hizmet $(adb -s $d shell dumpsys activity services $PKG | grep -oE "ServiceRecord[^}]*|isForeground=[a-z]*" | tr '\n' ' ')" >> $OUT/steps.txt
  for i in $(seq 100); do adb -s $A logcat -d -s CIFT:I | grep -q "TUR $r" && break; sleep 2; done; sleep 2; adb -s $d shell am start -n $PKG/.MainActivity >/dev/null 2>&1; done ) & W=$!
son $A pair-send$T 340; kill $W 2>/dev/null; kill $H; yaz nearby
for d in $A $B; do adb -s $d exec-out screencap -p > $OUT/$d.png; done
grep -hE "FATAL EXCEPTION|ANR in $PKG" -A12 $OUT/log-*.txt | head -60 >> $OUT/steps.txt; exit 0
