#!/usr/bin/env bash
# Kısa sınama: kablo ve yaklaşma sahneleri, taşıma ekranı ve aktarım motoru (emülatörde USB ve Bluetooth yoktur).
set -u
APK="$1"; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p "$OUT"
adb(){ timeout 45 "$(type -P adb)" "$@"; } # takılan komut bütün sınamayı bekletmesin
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done; sleep 45; adb install -r "$APK" > "$OUT/install.txt" 2>&1; adb logcat -c
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher
for p in BLUETOOTH_SCAN BLUETOOTH_ADVERTISE BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES POST_NOTIFICATIONS READ_MEDIA_IMAGES READ_MEDIA_VIDEO; do adb shell pm grant $PKG android.permission.$p 2>/dev/null; done
adb shell cmd locale set-app-locales $PKG --locales tr
s(){ sleep "$2"; adb exec-out screencap -p > "$OUT/$1.png"; }
demo(){ adb shell am start -n $PKG/.MainActivity --es androp_demo $1 >/dev/null 2>&1; }
tap(){ adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  c=$(python3 -c "
import re,sys
for n in re.findall(r'<node [^>]*>',open('/tmp/ui.xml',encoding='utf-8').read()):
    if 'text=\"'+sys.argv[1]+'\"' in n:
        x,y,X,Y=map(int,re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',n).groups()); print((x+X)//2,(y+Y)//2); break" "$1"); [ -n "$c" ] && adb shell input tap $c || echo "BULUNAMADI $1" >> "$OUT/steps.txt"; }
film(){ demo inbox; sleep 5; ( adb shell screenrecord --time-limit $3 /sdcard/$1.mp4 ) & sleep 1; demo $2; wait; adb pull /sdcard/$1.mp4 "$OUT/$1.mp4" >/dev/null 2>&1; s $1-son 1; adb shell am force-stop $PKG; sleep 2; }
demo inbox; sleep 20; for n in 1 2 3; do adb shell input keyevent BACK; sleep 1; done; demo inbox; sleep 3
F=/sdcard/Android/data/$PKG/files/sinama.txt; demo inbox; sleep 25; b=$(date +%s); demo self; for n in $(seq 100); do sleep 5; adb shell cat $F 2>/dev/null | grep -q BİTTİ && break; done
echo "SÜRE $(( $(date +%s)-b )) sn" >> "$OUT/steps.txt"; adb shell cat $F | tr -d '\r' | sed 's/^/MOTOR /' >> "$OUT/steps.txt"
adb logcat -d -v time > "$OUT/logcat1.txt"
canli(){ [ "$(adb shell echo ok 2>/dev/null | tr -d "\r")" = ok ] && echo "CANLI $1" >> "$OUT/steps.txt" || { echo "EMULATOR OLDU: $1" >> "$OUT/steps.txt"; exit 0; }; }
demo web-move; sleep 6; s 01-tasi 1; tap "Android"; s 02-android 2; tap "Devam et"; s 03-kablo-tak 6; tap "Yeni telefonum · buraya al"; s 03b-kablo 2; adb shell input keyevent BACK; s 04-geri 3; adb shell am force-stop $PKG; sleep 2
for m in cable cable-wait; do demo inbox; sleep 3; demo $m; s 05-$m 5; adb shell am force-stop $PKG; sleep 1; done
film kablo-gonder cable-out 18; film kablo-al cable-in 18; canli kablo-film
for t in 1 2; do for m in near-in near-out; do demo inbox; sleep 3; demo $m; for k in 1 2 3 4; do s 10-$m-$t-$k 5; done; canli $m-$t; adb shell am force-stop $PKG; done; done
for m in near-met near-pick near-done; do demo inbox; sleep 4; demo $m; s 06-$m 9; canli $m; done; adb shell dumpsys gfxinfo $PKG | grep -E "Total frames|Janky|percentile" | head -6 | sed "s/^/KARE /" >> "$OUT/steps.txt"; adb shell am force-stop $PKG; sleep 1
demo inbox; sleep 4; demo move-pick; sleep 4; s 07-neleri 4; adb shell input swipe 500 1700 500 600 300; s 07b-neleri 3; adb shell am force-stop $PKG; sleep 1
adb shell cmd uimode night no; demo inbox; sleep 4; demo cable-out; s 08-acik-tema 6; canli acik-tema; adb shell am force-stop $PKG; demo inbox; sleep 4; tap "Ayarlar"; s 09-ayarlar 3; adb shell input swipe 500 1700 500 900 300; s 09b-ayarlar 2; adb shell cmd uimode night yes; adb shell am force-stop $PKG
adb logcat -d -v time > "$OUT/logcat.txt"; grep -A30 "FATAL EXCEPTION" "$OUT/logcat.txt" > "$OUT/crash.txt"; echo "ÇÖKME $(grep -c 'FATAL EXCEPTION' "$OUT/logcat.txt")" >> "$OUT/steps.txt"
film yakin near 9; canli film-yakin; film yakin-al near-in 18; canli film-al; film yakin-gonder near-out 18; canli film-gonder
adb logcat -d -v time > "$OUT/logcat.txt"; echo "ÇÖKME SON $(grep -c "FATAL EXCEPTION" "$OUT/logcat.txt")" >> "$OUT/steps.txt"
