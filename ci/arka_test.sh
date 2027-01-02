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
IP=$(adres wlan0); D=$(printf "GET / HTTP/1.1\r\nHost: $IP:8899\r\nConnection: close\r\n\r\n" | timeout 20 adb shell -T "nc -w 6 $IP 8899" 2>&1 | head -1 | tr -d '\r')
case "$D" in *200*) yaz "GEÇTİ adres: Wi-Fi dönünce sayfa aynı adreste";; *) yaz "KALDI adres: Wi-Fi dönünce 8899 yanıt vermedi ($D)";; esac
I2=$(adres eth0); adb shell input keyevent HOME; sleep 2
merhaba(){ G='{"name":"'$1'"}'; printf "POST /api/hello HTTP/1.1\r\nHost: $IP:8899\r\nX-Androp: 1\r\nConnection: close\r\nContent-Length: ${#G}\r\n\r\n$G" | timeout 20 adb shell -T "nc -w 6 -s $2 $IP 8899" 2>&1 | tee -a "$OUT/istek.txt" | tr -d '\r' | grep -o '"code":"[0-9]*"' | grep -o '[0-9]*'; }
K1=$(merhaba Birinci $IP); sleep 2; # nc kaynak adresini her sürümde değiştiremez; ikinci istek yol tablosundan başka adresle çıkar. Aynı adres ilk isteği düşürürdü.
adb shell "ip route show table local | grep '^local $IP '; ip route replace local $IP dev wlan0 table local proto kernel scope host src $I2; ip route get $IP" >> "$OUT/istek.txt" 2>&1
K2=$(merhaba Ikinci $I2); sleep 3
adb shell dumpsys notification --noredact > "$OUT/bildirim.txt"; N=$(grep -oE 'Kod [0-9]{3}|Code [0-9]{3}' "$OUT/bildirim.txt" | head -1 | grep -oE '[0-9]{3}')
adb shell ss -tn 2>/dev/null | grep 8899 >> "$OUT/istek.txt"
adb exec-out screencap -p > "$OUT/web-bildirim.png"; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 6
for n in 1 2 3; do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > "$OUT/onay.xml"; grep -q "$K1\|$K2" "$OUT/onay.xml" && break; sleep 3; done
adb exec-out screencap -p > "$OUT/onay.png"; E=$(grep -oE "$K1|$K2" "$OUT/onay.xml" | head -1)
if [ -z "$K1" ] || [ -z "$K2" ] || [ -z "$E" ]; then yaz "DÜZENEK web bildirimi: istek $K1 / $K2, onay ekranı '$E', bildirim $N"; elif [ "$E" != "$K1" ]; then yaz "DÜZENEK web bildirimi: ilk istek düştü (ekran $E, bildirim $N)"; elif [ "$N" = "$E" ]; then yaz "GEÇTİ web bildirimi: bildirim ve onay ekranı aynı cihaz ($E, ikinci $K2)"; else yaz "KALDI web bildirimi: onay ekranı $E, bildirim $N"; fi
# Kutucuk: eşleşme sınaması "kuruldu" bayrağını açar; sonra uygulama gerçek hâliyle başlar ve arkaya alınır.
adb shell am force-stop $PKG; demo pair-take 8; adb shell am force-stop $PKG; sleep 1; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 15; adb exec-out screencap -p > "$OUT/kutucuk-once.png"; adb shell input keyevent HOME; sleep 5
T=$PKG/$PKG.transfer.VisibilityTile; adb shell dumpsys package $PKG | grep -q 'androp/.VisibilityTile' && T=$PKG/$PKG.VisibilityTile
adb shell cmd statusbar add-tile $T; sleep 3; adb shell cmd statusbar expand-settings; sleep 4; adb shell cmd statusbar click-tile $T; sleep 5; adb logcat -c
adb shell cmd statusbar click-tile $T; sleep 10; adb logcat -d -v time > "$OUT/kutucuk.txt"; adb exec-out screencap -p > "$OUT/kutucuk.png"
R=$(grep -ac "requested discovery to start" "$OUT/kutucuk.txt"); G=$(grep -ac "requested advertising to start" "$OUT/kutucuk.txt")
if [ "$G" = 0 ]; then yaz "DÜZENEK kutucuk: görünürlük açılmadı (arama $R)"; elif [ "$R" = 0 ]; then yaz "GEÇTİ kutucuk: arkada görünür oldu ($G), arama başlatmadı"; else yaz "KALDI kutucuk: arkada $R kez tam arama başladı (görünürlük $G)"; fi
adb logcat -d -v time > "$OUT/logcat.txt"; yaz "çökme: $(grep -c 'FATAL EXCEPTION' "$OUT/logcat.txt")"
