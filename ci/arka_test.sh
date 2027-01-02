#!/usr/bin/env bash
# Arka plan: Wi-Fi gidince dinleyici kapanmalı, bildirim ile onay ekranı aynı cihazı göstermeli, kutucuk arkada arama başlatmamalı.
set -u
APK="$1"; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p "$OUT"
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done; sleep 25
yaz(){ echo "$1" >> "$OUT/steps.txt"; }
adb root >/dev/null 2>&1; sleep 4; adb wait-for-device
adb install -r -g "$APK" >/dev/null 2>&1; adb logcat -G 16M; adb logcat -c
demo(){ adb shell am start -n $PKG/.MainActivity --es androp_demo $1 >/dev/null 2>&1; sleep "$2"; }
dinle(){ P=$(adb shell pidof $PKG | tr -d '\r'); adb shell "cat /proc/$P/task/*/comm" | grep -c '^androp-ad'; }
kilit(){ adb shell dumpsys wifi | grep -c 'androp:name'; }
adres(){ adb shell ip -4 addr show $1 | grep -o 'inet [0-9.]*' | cut -d' ' -f2 | tr -d '\r'; }
demo inbox 15; demo web 14; a=$(dinle); ka=$(kilit)
adb shell svc wifi disable; sleep 12; b=$(dinle); kb=$(kilit); adb exec-out screencap -p > "$OUT/wifi-yok.png"
adb shell svc wifi enable; sleep 30; c=$(dinle)
[ "$a" = 1 ] && [ "$b" = 0 ] && [ "$c" = 1 ] && yaz "GEÇTİ ad: dinleyici $a -> Wi-Fi yokken $b -> dönünce $c (kilit $ka -> $kb)" || yaz "KALDI ad: dinleyici $a -> Wi-Fi yokken $b -> dönünce $c (kilit $ka -> $kb)"
IP=$(adres wlan0); I2=$(adres eth0); adb shell input keyevent HOME; sleep 2
merhaba(){ G='{"name":"'$1'"}'; printf "POST /api/hello HTTP/1.1\r\nHost: $IP:8899\r\nX-Androp: 1\r\nConnection: close\r\nContent-Length: ${#G}\r\n\r\n$G" | timeout 20 adb shell -T "nc -w 6 -s $2 $IP 8899" | tr -d '\r' | grep -o '"code":"[0-9]*"' | grep -o '[0-9]*'; }
K1=$(merhaba Birinci $IP); sleep 2; K2=$(merhaba Ikinci $I2); sleep 3
adb shell dumpsys notification --noredact > "$OUT/bildirim.txt"; N=$(grep -oE 'Kod [0-9]{3}|Code [0-9]{3}' "$OUT/bildirim.txt" | head -1 | grep -oE '[0-9]{3}')
if [ -z "$K1" ] || [ -z "$K2" ]; then yaz "DÜZENEK web bildirimi: iki istek kurulamadı ($K1 / $K2, $IP $I2)"; elif [ "$N" = "$K1" ]; then yaz "GEÇTİ web bildirimi: ekrandaki sırayla aynı ($K1, ikinci $K2)"; else yaz "KALDI web bildirimi: ekran $K1 derken bildirim $N (ikinci $K2)"; fi
adb exec-out screencap -p > "$OUT/web-bildirim.png"
adb shell am force-stop $PKG; demo inbox 10; adb shell input keyevent HOME; sleep 4
adb shell cmd statusbar add-tile $PKG/$PKG.VisibilityTile; sleep 3; adb shell cmd statusbar expand-settings; sleep 4; adb logcat -c
adb shell cmd statusbar click-tile $PKG/$PKG.VisibilityTile; sleep 8; adb logcat -d -v time > "$OUT/kutucuk.txt"; adb exec-out screencap -p > "$OUT/kutucuk.png"
R=$(grep -a "erkamyazilim\|NearbyConnections" "$OUT/kutucuk.txt" | grep -ac "startDiscovery\|Discovery started"); G=$(grep -a "NearbyConnections" "$OUT/kutucuk.txt" | grep -aic "startAdvertising\|advertising started\|Started.*advertis"); yaz "BİLGİ kutucuk: arama $R, görünme $G"
adb logcat -d -v time > "$OUT/logcat.txt"; yaz "çökme: $(grep -c 'FATAL EXCEPTION' "$OUT/logcat.txt")"
