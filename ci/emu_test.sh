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
tap "Androp Web"; shot 11-web 3; adb shell screenrecord --time-limit 14 /sdcard/web.mp4; adb pull /sdcard/web.mp4 "$OUT/web.mp4" >/dev/null 2>&1; adb shell input keyevent BACK; sleep 2
tap "Ayarlar"; sleep 2; tap "Açık"; shot 12-acik-tema 3; tap "Koyu"; sleep 1
tap "Paylaş"; shot 13-paylas-son 3
# Androp Web: gerçek sunucu, gerçek galeri. Sayfa cihazın kendi içinden curl ile istenir.
python3 - <<'PY'
import zlib,struct,random
def png(path,c):
    w=h=700; rows=b''.join(b'\0'+bytes(v for x in range(w) for v in (c[0]*(h-y)//h+20,c[1]*(x+y)//(2*w),c[2])) for y in range(h))
    k=lambda t,d: struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d))
    open(path,'wb').write(b'\x89PNG\r\n\x1a\n'+k(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+k(b'IDAT',zlib.compress(rows))+k(b'IEND',b''))
for i in range(6): png(f'/tmp/foto{i}.png',(40*i,200-20*i,120+20*i))
PY
adb shell mkdir -p /sdcard/Pictures/Test; for i in 0 1 2 3 4 5; do adb push /tmp/foto$i.png /sdcard/Pictures/Test/ >/dev/null 2>&1; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/Test/foto$i.png >/dev/null 2>&1; done; sleep 5
demo(){ adb shell am start -n $PKG/.MainActivity --es androp_demo $1 >/dev/null 2>&1; }
web(){ adb shell curl -s -m 60 -H "'X-Androp: 1'" "$@"; }
webtest(){ # mod, ad
  demo web-$1; shot 20-$2-baglan 6
  IP=$(adb shell ip -4 addr show wlan0 | grep -o 'inet [0-9.]*' | cut -d' ' -f2 | tr -d '\r'); U="http://$IP:8899"
  echo "WEB $1: adres $U sayfa=$(web -o /dev/null -w '%{http_code}' $U/ ) ikinci=$(web -o /dev/null -w '%{http_code}' $U/)" >> "$OUT/steps.txt"
  C=$(web -D - -o /dev/null -d "'{\"name\":\"iPhone\"}'" $U/api/hello | grep -i set-cookie | grep -o 'androp=[0-9a-f]*'); shot 21-$2-onay 3
  tap "İzin ver"; sleep 2; web -b "$C" $U/api/state > "$OUT/web-$1.json"; echo "WEB $1 durum: $(head -c 700 "$OUT/web-$1.json")" >> "$OUT/steps.txt"
}
webtest to tasi
web -b "$C" $U/zip/photo/1 -o /data/local/tmp/a.zip; adb pull /data/local/tmp/a.zip "$OUT/a.zip" >/dev/null 2>&1; echo "WEB zip: $(python3 -c "import zipfile;z=zipfile.ZipFile('$OUT/a.zip');print(z.testzip(),len(z.namelist()),z.namelist()[:3])" 2>&1 | tail -1)" >> "$OUT/steps.txt"; rm -f "$OUT/a.zip"
web -b "$C" $U/t/0 -o /data/local/tmp/t.jpg; adb pull /data/local/tmp/t.jpg "$OUT/kucuk.jpg" >/dev/null 2>&1
shot 22-tasi-canli 3; sleep 6; echo "WEB appstore: $(web -b "$C" $U/api/apps)" >> "$OUT/steps.txt"
webtest from gelen
head -c 80000000 /dev/urandom > /tmp/film.mp4; adb push /tmp/film.mp4 /data/local/tmp/film.mp4 >/dev/null 2>&1
echo "WEB yükleme: $(web -b "$C" -w ' %{time_total}sn' --data-binary @/data/local/tmp/film.mp4 "'$U/api/up?name=film.mp4'")" >> "$OUT/steps.txt"
for n in 1 2; do adb push /tmp/foto$n.png /data/local/tmp/f.png >/dev/null 2>&1; echo "WEB aynı ad: $(web -b "$C" --data-binary @/data/local/tmp/f.png "'$U/api/up?name=IMG_0001.png'")" >> "$OUT/steps.txt"; done
echo "WEB dosyalar: $(adb shell ls /sdcard/Pictures/Androp /sdcard/Movies/Androp | tr '\r\n' '  ') özet: $(adb shell sha256sum /sdcard/Movies/Androp/film.mp4 | cut -c1-16) / $(sha256sum /tmp/film.mp4 | cut -c1-16)" >> "$OUT/steps.txt"
shot 23-gelen-canli 2
# Ekran kapalıyken ve uygulama arkadayken de cevap vermeli.
adb shell input keyevent HOME; sleep 2; adb shell input keyevent POWER; sleep 20; echo "WEB ekran kapalı: $(web -b "$C" -o /dev/null -w '%{http_code}' $U/api/state)" >> "$OUT/steps.txt"
adb shell input keyevent WAKEUP; sleep 1; adb shell wm dismiss-keyguard; sleep 2
adb shell am start -a android.intent.action.VIEW -d "$U/" >/dev/null 2>&1; shot 24-tarayici 10
demo web-stop; sleep 2; echo "WEB durunca: $(web -o /dev/null -w '%{http_code}' $U/)" >> "$OUT/steps.txt"
demo web-move; shot 25-eski-yeni 4; tap "Devam et"; shot 26-neleri 5; adb shell input keyevent BACK; sleep 1
tap "Yeni telefonum"; tap "Android"; tap "Devam et"; shot 27-yeni-android 3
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
for v in 1.2.0 1.6.1 1.7.0; do
  curl -sfL -o /tmp/$v.apk "https://github.com/mitturkeyhack/Androp/raw/yayin/apk/Androp-$v.apk"
  r=$(adb install -r /tmp/$v.apk 2>&1 | tail -1)
  adb logcat -c; adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
  echo "GÜNCELLEME $v: $r | pid=$(adb shell pidof $PKG) | çökme=$(adb logcat -d | grep -c 'FATAL EXCEPTION')" >> "$OUT/steps.txt"
done
exit 0
