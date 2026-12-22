#!/usr/bin/env bash
# Androp emülatör testi: kur, izin ver, aç, ekranları gez, görüntü + log topla.
set -u
APK="$1"; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p "$OUT"
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
sleep 25; adb shell input keyevent KEYCODE_HOME; sleep 5
adb shell settings put global window_animation_scale 1
adb install -r "$APK" > "$OUT/install.txt" 2>&1
for p in BLUETOOTH_SCAN BLUETOOTH_ADVERTISE BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION; do adb shell pm grant $PKG android.permission.$p 2>/dev/null; done
adb logcat -c
shot(){ sleep "${2:-3}"; adb exec-out screencap -p > "$OUT/$1.png"; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1; }
hold(){ # metni içeren ilk öğeye uzun bas
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  c=$(python3 - "$1" <<'PY'
import sys,re
t=open('/tmp/ui.xml',encoding='utf-8').read(); w=sys.argv[1]
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0); tx=re.search(r'text="([^"]*)"',n)
    if tx and w in tx.group(1):
        b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
        if b: x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2); break
PY
)
  if [ -n "$c" ]; then adb shell input swipe $c $c 900; echo "hold '$1' -> $c" >> "$OUT/steps.txt"; else echo "BULUNAMADI(hold) '$1'" >> "$OUT/steps.txt"; fi
}
dismiss(){ for w in "Close app" "Wait" "Uygulamayı kapat" "Bekle"; do _tap "$w" quiet; done; }
tap(){ dismiss; _tap "$1"; }
_tap(){ # metne göre dokun
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
  c=$(python3 - "$1" <<'PY'
import sys,re
t=open('/tmp/ui.xml',encoding='utf-8').read(); w=sys.argv[1]
for m in re.finditer(r'<node [^>]*>',t):
    n=m.group(0)
    if f'text="{w}"' in n or f'content-desc="{w}"' in n:
        b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
        if b: x1,y1,x2,y2=map(int,b.groups()); print((x1+x2)//2,(y1+y2)//2); break
PY
)
  if [ -n "$c" ]; then adb shell input tap $c; echo "tap '$1' -> $c" >> "$OUT/steps.txt"; sleep 1; elif [ "${2:-}" != quiet ]; then echo "BULUNAMADI '$1'" >> "$OUT/steps.txt"; fi
}
adb shell am start -W -n $PKG/.MainActivity > "$OUT/start.txt" 2>&1
sleep 6; dismiss; shot 01-acilis 2
# Fotoğraf ve bildirim izni bilerek reddedilir: uygulama yine de açılmalı.
sleep 3; tap "İzin ver ve başla"; shot 01b-izin-penceresi 3
for n in 1 2 3; do for w in "Don’t allow" "Don't allow"; do _tap "$w" quiet; done; sleep 2; done
shot 02-sonra-izin 3
if grep -q 'text="Gelen"' "$OUT/02-sonra-izin.xml"; then echo "GEÇTİ: izin reddinde uygulama açıldı"; else echo "KALDI: izin ekranında takıldı"; fi >> "$OUT/steps.txt"
for p in POST_NOTIFICATIONS READ_MEDIA_IMAGES READ_MEDIA_VIDEO; do adb shell pm grant $PKG android.permission.$p 2>/dev/null; done
for t in "Gelen:03-gelen" "Cihazlar:04-cihazlar" "Ayarlar:05-ayarlar" "Paylaş:06-paylas"; do tap "${t%%:*}"; shot "${t##*:}" 3; done
tap "Gönder"; shot 07-gonder 3
adb shell input keyevent BACK; shot 08-geri 2
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 4
tap "Cihazlar"; sleep 2
tap "QR ile bağlan"; shot 09-qr 3; adb shell pm grant $PKG android.permission.CAMERA 2>/dev/null; tap "Kod tara"; shot 09b-qr-tara 4; adb shell input keyevent BACK; sleep 2; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 3; tap "Cihazlar"; sleep 2
tap "Yeni telefona taşı"; shot 10-tasi 3; adb shell input keyevent BACK; sleep 2
tap "Bilgisayara / iPhone'a gönder"; shot 11-web 3; adb shell screenrecord --time-limit 14 /sdcard/web.mp4; adb pull /sdcard/web.mp4 "$OUT/web.mp4" >/dev/null 2>&1; adb shell input keyevent BACK; sleep 2
tap "Ayarlar"; sleep 2; tap "Açık"; shot 12-acik-tema 3; tap "Koyu"; sleep 1
tap "Paylaş"; shot 13-paylas-son 3
adb shell am start -n $PKG/.MainActivity --es androp_demo search-empty >/dev/null 2>&1; sleep 2
( adb shell screenrecord --time-limit 16 /sdcard/arama.mp4 ) & sleep 2
for m in search-3 search-6 search-connect search-empty; do adb shell am start -n $PKG/.MainActivity --es androp_demo $m >/dev/null 2>&1; sleep 3; done; wait
adb pull /sdcard/arama.mp4 "$OUT/arama.mp4" >/dev/null 2>&1
tap "Herkese görünür · 10 dk"; tap "Kapalı"; sleep 3
for n in 1 2 3; do adb exec-out screencap -p > "$OUT/13-kapali-$n.png"; sleep 2; done
tap "Kapalı"; tap "Herkese görünür · 10 dk"; sleep 2
for m in search-6 search-connect search-empty; do adb shell am start -n $PKG/.MainActivity --es androp_demo $m >/dev/null 2>&1; shot 13-$m 3; done
for m in active paused lost; do adb shell am start -n $PKG/.MainActivity --es androp_demo $m >/dev/null 2>&1; shot 13-akis-$m 4; done
adb shell am start -n $PKG/.MainActivity --es androp_demo active >/dev/null 2>&1; sleep 2
adb shell screenrecord --time-limit 5 /sdcard/akis.mp4; adb pull /sdcard/akis.mp4 "$OUT/akis.mp4" >/dev/null 2>&1
adb shell dumpsys gfxinfo $PKG | grep -E "Total frames|Janky frames|percentile" | head -8 > "$OUT/akis-kare.txt"
adb shell am start -n $PKG/.MainActivity --es androp_demo done >/dev/null 2>&1; shot 14-tamamlandi 5
tap "Alınanları sil"; shot 15-silme-sayfasi 3; tap "Vazgeç"; sleep 2
adb shell am start -n $PKG/.MainActivity --es androp_demo inbox >/dev/null 2>&1; shot 16-gelen-dolu 5
hold "Demo"; shot 17-secim-modu 3
adb shell dumpsys activity activities | grep -i "mResumedActivity" > "$OUT/resumed.txt" 2>&1
adb logcat -d -v time > "$OUT/logcat.txt"
grep -E "FATAL EXCEPTION" -A 30 "$OUT/logcat.txt" > "$OUT/crash.txt" || echo "Çökme yok" > "$OUT/crash.txt"
pidof_out=$(adb shell pidof $PKG); echo "pid: ${pidof_out:-YOK}" >> "$OUT/steps.txt"

# Kullanıcının yaptığı gibi: imzalı sürümler sırayla üst üste kurulur ve açılır.
adb uninstall $PKG >/dev/null 2>&1
for v in 1.2.0 1.6.0 1.6.1; do
  curl -sfL -o /tmp/$v.apk "https://github.com/mitturkeyhack/Androp/raw/yayin/apk/Androp-$v.apk"
  r=$(adb install -r /tmp/$v.apk 2>&1 | tail -1)
  adb logcat -c; adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
  echo "GÜNCELLEME $v: $r | pid=$(adb shell pidof $PKG) | çökme=$(adb logcat -d | grep -c 'FATAL EXCEPTION')" >> "$OUT/steps.txt"
done
exit 0
