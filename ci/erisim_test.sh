#!/usr/bin/env bash
# Erişilebilirlik ve küçük ekran sınaması: adsız düğme, kesilen düğme, geri tuşu, kaybolan seçim.
set -u
APK="$1"; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p "$OUT"
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done; sleep 25
adb install -r -g "$APK" >/dev/null 2>&1; adb shell cmd locale set-app-locales $PKG --locales tr
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 0; done
adb shell settings put system accelerometer_rotation 0
yaz(){ echo "$1" >> "$OUT/steps.txt"; }
demo(){ adb shell am start -n $PKG/.MainActivity --es androp_demo $1 >/dev/null 2>&1; sleep "${2:-4}"; }
agac(){ adb shell rm -f /sdcard/ui.xml; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; rm -f /tmp/ui.xml; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1; [ -s /tmp/ui.xml ]; }
cek(){ adb exec-out screencap -p > "$OUT/$1.png"; cp /tmp/ui.xml "$OUT/$1.xml" 2>/dev/null; }
var(){ agac; grep -qF "$1" /tmp/ui.xml; }
bas(){ agac; c=$(python3 ci/erisim.py yer "$1"); [ -n "$c" ] && adb shell input tap $c; sleep "${2:-2}"; }
denetle(){ agac || { yaz "KALDI $1: ekran ağacı alınamadı"; cek "$1"; return; }; yaz "$(python3 ci/erisim.py adsiz "$1")"; cek "$1"; }
bul(){ # ekranda ya da kaydırınca bütünüyle görünen düğme
  for n in 1 2 3 4 5 6; do agac; r=$(python3 ci/erisim.py tam "$2"); [ "$r" = evet ] && break; set -- "$1" "$2"; adb shell input swipe $((SW/2)) $((SH*70/100)) $((SW/2)) $((SH*35/100)) 400; sleep 1; done
  cek "$1"; [ "$r" = evet ] && yaz "GEÇTİ $1: \"$2\" ulaşılır" || yaz "KALDI $1: \"$2\" ekranda bütünüyle yok ($r)"; }
boy(){ read SW SH <<< $(adb shell dumpsys window displays | grep -o "cur=[0-9]*x[0-9]*" | head -1 | tr -d '\r' | sed 's/cur=//;s/x/ /'); }
demo inbox 15; boy
# 1) Her tıklanabilir öğenin ekran okuyucuya söyleyecek bir adı olmalı.
denetle ad-gelen; hold=$(python3 ci/erisim.py yer "Demo"); 
yaz "$(python3 ci/erisim.py sekme "Gelen")"; yaz "$(python3 ci/erisim.py sekme "Alınanlar")"
[ -n "$hold" ] && { adb shell input swipe $hold $hold 900; sleep 2; denetle ad-secim; adb shell input keyevent BACK; sleep 1; }
bas "Ayarlar"; denetle ad-ayarlar; yaz "$(python3 ci/erisim.py anahtar)"
adb shell input swipe $((SW/2)) $((SH*75/100)) $((SW/2)) $((SH*25/100)) 400; sleep 1; denetle ad-ayarlar-2; yaz "$(python3 ci/erisim.py anahtar)"
bas "Cihazlar"; denetle ad-cihazlar; bas "Paylaş"; denetle ad-paylas
demo cok-offer-6 5; denetle ad-istek; demo cok-active-6 5; denetle ad-aktarim
# 2) Aktarım sürerken geri hareketi sormadan durdurmamalı.
adb shell input keyevent BACK; sleep 2; if var "durdurulsun mu"; then yaz "GEÇTİ geri: önce soruyor"; else yaz "KALDI geri: aktarım sorulmadan bitti"; fi; cek geri
bas "Devam et"; if var "Duraklat"; then yaz "GEÇTİ geri: aktarım sürüyor"; else yaz "KALDI geri: aktarım ekranı gitti"; fi
adb shell input keyevent BACK; sleep 1; bas "Durdur"; if var "Duraklat"; then yaz "KALDI durdur: hâlâ sürüyor"; else yaz "GEÇTİ durdur: aktarım bitti"; fi
# 3) Karanlık tema açılınca seçim durmalı.
adb shell mkdir -p /sdcard/Pictures/Test; adb exec-out screencap -p > /tmp/a.png; adb push /tmp/a.png /sdcard/Pictures/Test/a.png >/dev/null 2>&1; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/Test/a.png >/dev/null; sleep 3
demo search-6; bas "Birden çok kişiye gönder"; bas "Sadullah"; bas "Huawei Y7"; bas "2 kişiye gönder" 4; bas "Fotoğraflar" 4
bas "a.png"; agac; a=$(grep -oE '[0-9]+ (öğe )?seçil[^"]*' /tmp/ui.xml | head -1); denetle ad-secici
adb shell cmd uimode night yes >/dev/null; sleep 5; agac; b=$(grep -oE '[0-9]+ (öğe )?seçil[^"]*' /tmp/ui.xml | head -1); cek tema-sonra; adb shell cmd uimode night no >/dev/null
[ -n "$a" ] && [ "${a:0:1}" != 0 ] && [ "$a" = "$b" ] && yaz "GEÇTİ tema: $a -> $b" || yaz "KALDI tema: seçim $a -> $b"
adb shell am force-stop $PKG
# 4) En büyük yazı, küçük ekran: düğmeler kesilmeden durmalı.
if [ $SW -lt $SH ]; then
adb shell settings put system font_scale 2.0; d=$(adb shell wm density | grep -o "[0-9]*" | tail -1 | tr -d '\r'); adb shell wm density $((SW*160/330)); sleep 4
demo inbox 12; boy; cek buyuk-gelen; demo cok-offer-6 5; bul buyuk-istek "Kabul et"; demo cok-active-6 5; cek buyuk-aktarim; bul buyuk-iptal "İptal"
adb shell am force-stop $PKG; demo inbox 10; bas "Ayarlar"; cek buyuk-ayarlar; adb shell input swipe $((SW/2)) $((SH*70/100)) $((SW/2)) $((SH*20/100)) 400; sleep 1; cek buyuk-ayarlar-2; bas "Paylaş"; cek buyuk-paylas
adb shell settings put system font_scale 1.0; adb shell wm density reset; adb shell am force-stop $PKG; sleep 3
fi
# 5) Yatay telefonda bilgisayar onayı: kapatılamayan pencerenin düğmeleri ekranda olmalı.
demo inbox 12; adb shell cmd window user-rotation lock $([ $SW -lt $SH ] && echo 1 || echo 0); sleep 4; boy; yaz "yatay ekran: $SW x $SH"
demo web 8; IP=$(adb shell ip -4 addr show wlan0 | grep -o 'inet [0-9.]*' | cut -d' ' -f2 | tr -d '\r'); rm -f /tmp/androp-cerez
( timeout 100 python3 ci/web_test.py "$OUT" "$IP" hello 2>> "$OUT/web-hata.txt" ) & sleep 8; cek yatay-onay-ilk; bul yatay-onay "İzin ver"; wait
demo web-stop 2; adb shell am force-stop $PKG; demo search-empty 10; bas "Metin, bağlantı"; adb shell input swipe $((SW/2)) $((SH*70/100)) $((SW/2)) $((SH*30/100)) 300; cek yatay-metin
adb logcat -d -v time > "$OUT/logcat.txt"; yaz "çökme: $(grep -c 'FATAL EXCEPTION' "$OUT/logcat.txt")"; grep -A8 "FATAL EXCEPTION" "$OUT/logcat.txt" | head -20 >> "$OUT/steps.txt"
