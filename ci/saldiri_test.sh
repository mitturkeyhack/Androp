#!/usr/bin/env bash
# Kendi uygulamamız, kendi sanal telefonumuz: izinsiz ve bozuk istekler uygulamayı kapatmamalı.
set -u
APK="$1"; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p "$OUT"
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done; sleep 25
yaz(){ echo "$1" >> "$OUT/steps.txt"; }
adb install -r -g "$APK" >/dev/null 2>&1; adb logcat -c
demo(){ adb shell am start -n $PKG/.MainActivity --es androp_demo $1 >/dev/null 2>&1; sleep "$2"; }
demo inbox 15
for s in ayrac ses baglanti; do
  demo web 10; IP=$(adb shell ip -4 addr show wlan0 | grep -o 'inet [0-9.]*' | cut -d' ' -f2 | tr -d '\r'); P=$(adb shell pidof $PKG | tr -d '\r')
  R=$(timeout 200 python3 ci/saldiri.py $s "$IP" 2>&1 | tail -1); sleep 4; Q=$(adb shell pidof $PKG | tr -d '\r')
  if [ -n "$P" ] && [ "$P" = "$Q" ] && [[ "$R" == iyi* ]]; then yaz "GEÇTİ $s: uygulama açık ($P), $R"; else yaz "KALDI $s: süreç $P -> ${Q:-kapandı}, $R"; fi
  adb exec-out screencap -p > "$OUT/$s.png"; demo web-stop 3
done
adb logcat -d -v time > "$OUT/logcat.txt"; yaz "çökme: $(grep -c 'FATAL EXCEPTION' "$OUT/logcat.txt")"; grep -A4 "FATAL EXCEPTION" "$OUT/logcat.txt" | cut -c1-200 | head -12 >> "$OUT/steps.txt"
