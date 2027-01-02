#!/usr/bin/env bash
# Androp emülatör testi: kur, izin ver, aç, ekranları gez, görüntü + log topla.
set -u
git log -1 --format=%B | grep -q '\[imzalı\]' && exec bash ci/imzali_test.sh
git log -1 --format=%B | grep -q '\[arka\]' && exec bash ci/arka_test.sh "$1"
git log -1 --format=%B | grep -q '\[saldırı\]' && exec bash ci/saldiri_test.sh "$1"
git log -1 --format=%B | grep -q '\[erişim\]' && exec bash ci/erisim_test.sh "$1"
git log -1 --format=%B | grep -q '\[kablo\]' && exec bash ci/kablo_test.sh "$1"
APK="$1"; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p "$OUT"
adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
sleep 25; adb shell input keyevent KEYCODE_HOME; sleep 5
adb shell settings put global window_animation_scale 1
adb install -r "$APK" > "$OUT/install.txt" 2>&1
for p in BLUETOOTH_SCAN BLUETOOTH_ADVERTISE BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION WRITE_EXTERNAL_STORAGE READ_EXTERNAL_STORAGE; do adb shell pm grant $PKG android.permission.$p 2>/dev/null; done
adb shell cmd locale set-app-locales $PKG --locales tr; adb logcat -c
set -- $(adb shell wm size | grep -o "[0-9]*x[0-9]*" | tail -1 | tr x " " | tr -d "\r"); W=$1; H=$2; [ "$(adb shell dumpsys window displays | grep -o "cur=[0-9]*x[0-9]*" | head -1)" = "cur=${H}x${W}" ] && { W=$2; H=$1; }
orta(){ adb shell input tap $((W/2)) $((H*30/100)); }
# Ekran ağacı yalnızca istenince alınır: sürekli animasyonda uiautomator her seferinde 10 sn bekler.
shot(){ sleep "${2:-3}"; adb exec-out screencap -p > "$OUT/$1.png"; [ -z "${3:-}" ] || { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1; }; }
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
tap(){ _tap "$1"; }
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
# Yoğun telefonda ekrandan çıkıp dönme tek karede birleşebilir: uygulama yine de görünür olmalı (son Nearby isteği "start").
gorunur(){
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es androp_demo pair-take >/dev/null 2>&1; sleep 25
  son(){ adb logcat -d | grep -oE "requested advertising to (start|stop)" | tail -1 | grep -oE "start|stop"; }
  echo "görünür başlangıç: $(son)" >> "$OUT/steps.txt"
  for n in 1 2 3 4; do
    P=$(adb shell pidof $PKG | tr -d '\r'); [ $n = 4 ] || adb shell su 0 kill -STOP $P
    adb shell input keyevent KEYCODE_HOME; sleep 3; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 1; [ $n = 4 ] || adb shell su 0 kill -CONT $P; sleep 9
    [ "$(son)" = start ] && echo "GEÇTİ görünür $n" >> "$OUT/steps.txt" || echo "KALDI görünür $n: son istek $(son), pid $P $(adb shell pidof $PKG)" >> "$OUT/steps.txt"
  done
}
if git log -1 --format=%B | grep -q '\[görünür\]'; then gorunur; adb logcat -d -v time > "$OUT/logcat.txt"; exit 0; fi
# Hızlı motor sınaması: hareketsiz ekranda, tanıtımsız. Yazılımla çizen emülatörde ana ekran animasyonu işlemciyi tüketir.
if git log -1 --format=%B | grep -q '\[motor-hızlı\]'; then
  F=/sdcard/Android/data/$PKG/files/sinama.txt; adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
  adb shell am start -n $PKG/.MainActivity --es androp_demo inbox >/dev/null 2>&1; sleep 90; b=$(date +%s)
  adb shell am start -n $PKG/.MainActivity --es androp_demo self >/dev/null 2>&1
  for n in $(seq 160); do sleep 5; adb shell cat $F 2>/dev/null | grep -q BİTTİ && break; done
  echo "SÜRE $(( $(date +%s)-b )) sn" >> "$OUT/steps.txt";  adb shell dumpsys notification --noredact > "$OUT/bildirim.txt"; adb shell cat $F | tr -d '\r' | sed 's/^/MOTOR /' >> "$OUT/steps.txt"; 
  # Ekran dönünce pencere yeniden kurulmamalı: seçimler ve yazılanlar böyle durur.
  adb shell settings put system accelerometer_rotation 0; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 5; adb logcat -b events -c
  x=$(adb shell dumpsys window displays | grep -o "cur=[0-9]*x[0-9]*" | head -1); adb exec-out screencap -p > "$OUT/don1.png"
  adb shell settings put system user_rotation 1; sleep 8; y=$(adb shell dumpsys window displays | grep -o "cur=[0-9]*x[0-9]*" | head -1); adb exec-out screencap -p > "$OUT/don2.png"
  k=$(adb logcat -d -b events | grep -E "relaunch" | grep -c "$PKG"); adb shell settings put system user_rotation 0
  [ "$x" != "$y" ] && [ "$k" = 0 ] && echo "GEÇTİ dönme: $x -> $y, pencere korundu" >> "$OUT/steps.txt" || echo "KALDI dönme: $x -> $y, yeniden kurulma=$k" >> "$OUT/steps.txt"
  # Paylaş menüsünden adres yerine başka türde veri gelince çökmemeli.
  p1=$(adb shell pidof $PKG | tr -d '\r'); adb logcat -c; adb shell am start -a android.intent.action.SEND -t image/jpeg --ecn android.intent.extra.STREAM a.b/.C -n $PKG/.MainActivity >/dev/null 2>&1; sleep 6; p2=$(adb shell pidof $PKG | tr -d '\r')
  [ -n "$p1" ] && [ "$p1" = "$p2" ] && echo "GEÇTİ bozuk paylaşım: uygulama açık" >> "$OUT/steps.txt" || { echo "KALDI bozuk paylaşım: $p1 -> $p2" >> "$OUT/steps.txt"; adb logcat -d | grep -A6 "FATAL EXCEPTION" | head -8 >> "$OUT/steps.txt"; }
  adb logcat -c; gorunur
  adb logcat -d -v time > "$OUT/logcat.txt"; exit 0
fi
# Çok dosyalı ekranlar: eski ve yeni sürüm yan yana; açılışta donma ve kare süreleri.
if git log -1 --format=%B | grep -q '\[ekran\]'; then
  olc(){ # ad apk
    adb uninstall $PKG >/dev/null 2>&1; adb install -r -g "$2" >/dev/null 2>&1; adb shell am start -n $PKG/.MainActivity --es androp_demo inbox >/dev/null 2>&1; sleep 15
    for e in inbox-6 active-6 offer-6 done-6 inbox-2000 active-2000 offer-2000; do
      adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es androp_demo notes >/dev/null 2>&1; sleep 10; adb logcat -c; adb shell dumpsys gfxinfo $PKG reset >/dev/null
      adb shell am start -n $PKG/.MainActivity --es androp_demo cok-$e >/dev/null 2>&1; sleep 24
      adb exec-out screencap -p > "$OUT/$1-$e.png"; g=$(adb shell dumpsys gfxinfo $PKG | grep -E "Total frames|Janky frames:|90th|99th" | tr -d '\r' | sed 's/^ *//' | tr '\n' ' ')
      echo "EKRAN $1 $e | $g| $(adb logcat -d | grep -oE 'Skipped [0-9]+ frames|Davey! duration=[0-9]+ms' | sort -t= -k2 -n | tail -2 | tr '\n' ' ') $(adb shell dumpsys meminfo $PKG | grep 'TOTAL PSS' | grep -o '[0-9]*' | head -1) KB" >> "$OUT/steps.txt"
    done; }
  olc yeni "$APK"; olc eski eski.apk; adb logcat -d -v time > "$OUT/logcat.txt"; exit 0
fi
# Kıyas: commit iletisinde [kıyas] varsa eski ve yeni sürümün aktarım motoru aynı makinede sırayla ölçülür.
if git log -1 --format=%B | grep -q '\[kıyas\]'; then
  F=/sdcard/Android/data/$PKG/files/sinama.txt
  olc(){ # ad apk
    adb uninstall $PKG >/dev/null 2>&1; adb install -r "$2" >/dev/null 2>&1
    for p in BLUETOOTH_SCAN BLUETOOTH_ADVERTISE BLUETOOTH_CONNECT NEARBY_WIFI_DEVICES ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p 2>/dev/null; done
    adb shell am start -n $PKG/.MainActivity --es androp_demo inbox >/dev/null 2>&1; sleep 15
    adb exec-out screencap -p > "$OUT/kiyas-$1.png"
    adb shell am start -n $PKG/.MainActivity --es androp_demo self >/dev/null 2>&1; b=$(date +%s)
    for n in $(seq 28); do sleep 8; [ $((n%2)) = 1 ] && { echo "--- $1 $(( $(date +%s)-b )) sn"; adb shell top -b -H -n 1 -m 14 -o PID,TID,%CPU,CMD,CMDLINE | tail -15; } >> "$OUT/top.txt"; adb shell cat $F 2>/dev/null | grep -q BİTTİ && break; done
    echo "KIYAS $1 $(( $(date +%s)-b )) sn" >> "$OUT/steps.txt"; adb shell cat $F | tr -d '\r' | sed "s/^/MOTOR $1 /" >> "$OUT/steps.txt"
  }
  sleep 200
  if [ "$W" -gt "$H" ]; then olc yeni "$APK"; olc eski eski.apk; olc yeni2 "$APK"; else olc eski eski.apk; olc yeni "$APK"; olc eski2 eski.apk; fi
  adb logcat -d -v time > "$OUT/logcat.txt"; exit 0
fi
( adb shell screenrecord --time-limit 45 /sdcard/acilis.mp4 ) & sleep 1
adb shell am start -W -n $PKG/.MainActivity > "$OUT/start.txt" 2>&1
canli(){ adb shell echo ok 2>/dev/null | grep -q ok || { echo "KALDI: emülatör öldü ($1)" | tee -a "$OUT/steps.txt"; exit 1; }; }
sleep 5; canli splash; shot 01-acilis 1; canli sahne1; orta; shot 01-iphone 2; orta; shot 01-kilitli 3; shot 01-kabul 2; orta; sleep 2; canli sahneler
shot 01-ad 1; adb shell input text Sadullah; sleep 2; shot 01-ad-yazili 1; adb shell input keyevent 66; shot 01-damlalar 5; sleep 5; shot 01-hazirsin 1; canli damla; wait
adb pull /sdcard/acilis.mp4 "$OUT/acilis.mp4" >/dev/null 2>&1
# Teşhis: tanıtımdan sonra, temiz açılışta ve önceki sürümde aynı ölçüm; işlemciyi yiyen iş parçacıkları yazılır.
if git log -1 --format=%B | grep -q '\[kıyas2\]'; then
  F=/sdcard/Android/data/$PKG/files/sinama.txt; adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
  olc(){ adb exec-out screencap -p > "$OUT/kiyas-$1.png"; adb shell rm -f $F; adb shell am start -n $PKG/.MainActivity --es androp_demo self >/dev/null 2>&1; b=$(date +%s)
    for n in $(seq 40); do sleep 7; [ $((n%3)) = 1 ] && { echo "--- $1 $(( $(date +%s)-b )) sn"; adb shell "top -b -H -n 2 -d 3 -o PID,%CPU,CMD,CMDLINE -k -%CPU -m 14 | tail -14"; adb shell cat /proc/loadavg; } >> "$OUT/top.txt" 2>&1; adb shell cat $F 2>/dev/null | grep -q BİTTİ && break; done
    echo "KIYAS $1 $(( $(date +%s)-b )) sn" >> "$OUT/steps.txt"; adb shell cat $F | tr -d '\r' | sed "s/^/MOTOR $1 /" >> "$OUT/steps.txt"; }
  orta; sleep 120; olc tanitim
  adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 15; olc temiz
  adb install -r -d eski.apk >> "$OUT/install.txt" 2>&1; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 15; olc eski
  adb logcat -d -v time > "$OUT/logcat.txt"; exit 0
fi
# Kısa mod: commit iletisinde [motor] varsa yalnızca açılış ve aktarım motoru sınanır.
if git log -1 --format=%B | grep -q '\[motor\]'; then
  demo(){ adb shell am start -n $PKG/.MainActivity --es androp_demo $1 >/dev/null 2>&1; }
  adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS; orta; sleep 100; adb shell input keyevent BACK; sleep 3; adb exec-out screencap -p > "$OUT/motor-ekran.png"; b=$(date +%s); demo self
  for n in $(seq 100); do sleep 5; adb shell cat /sdcard/Android/data/$PKG/files/sinama.txt 2>/dev/null | grep -q BİTTİ && break; done; echo "KIYAS kartsız $(( $(date +%s)-b )) sn" >> "$OUT/steps.txt"
  adb shell cat /sdcard/Android/data/$PKG/files/sinama.txt | tr -d '\r' | sed 's/^/MOTOR /' >> "$OUT/steps.txt"; adb logcat -d -v time > "$OUT/logcat.txt"; exit 0
fi
# Fotoğraf ve bildirim izni bilerek reddedilir: uygulama yine de açılmalı.
orta; shot 01b-izin-penceresi 3
for n in 1 2 3; do for w in "Don’t allow" "Don't allow"; do _tap "$w" quiet; done; sleep 2; done
shot 02-sonra-izin 3 agac
if grep -q 'text="Gelen"' "$OUT/02-sonra-izin.xml"; then echo "GEÇTİ: izin reddinde uygulama açıldı"; else echo "KALDI: izin ekranında takıldı"; fi >> "$OUT/steps.txt"
for p in POST_NOTIFICATIONS READ_MEDIA_IMAGES READ_MEDIA_VIDEO; do adb shell pm grant $PKG android.permission.$p 2>/dev/null; done
sleep 3; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q "Yeni sürüm hazır" && { adb shell input keyevent BACK; sleep 2; }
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
webtest(){ # mod, ad
  rm -f /tmp/androp-cerez; demo web-$1; shot 20-$2-baglan 6
  IP=$(adb shell ip -4 addr show wlan0 | grep -o 'inet [0-9.]*' | cut -d' ' -f2 | tr -d '\r')
  w hello; shot 21-$2-onay 3; tap "İzin ver"; sleep 2
}
w(){ timeout 300 python3 ci/web_test.py "$OUT" "$IP" "$1" 2>> "$OUT/web-hata.txt"; }
webtest to tasi; w to; shot 22-tasi-canli 3
webtest from gelen; w from; shot 23-gelen-canli 2
# Ekran kapalıyken ve uygulama arkadayken de cevap vermeli.
adb shell input keyevent HOME; sleep 2; adb shell input keyevent POWER; sleep 20; w ekran-kapali
adb shell input keyevent WAKEUP; sleep 1; adb shell wm dismiss-keyguard; sleep 2
demo web-to; sleep 5; tap "Aynı ağda değiller: telefonun ağını aç"; shot 24-kendi-agi 12
demo web-stop; sleep 2; w durunca
# Hatırlanan bilgisayar: hatırla, oturumu kapat, yeniden aç; kod sorulmamalı.
demo web; sleep 6; rm -f /tmp/androp-cerez; IP=$(adb shell ip -4 addr show wlan0 | grep -o 'inet [0-9.]*' | cut -d' ' -f2 | tr -d '\r'); w hello; shot 30-hatirla-kapali 2; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1
c=$(python3 - <<'PY'
import re
t=open('/tmp/ui.xml',encoding='utf-8').read(); b=[re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n) for n in re.findall(r'<node [^>]*checkable="true"[^>]*>',t)]
if b: x,y,X,Y=map(int,b[-1].groups()); print((x+X)//2,(y+Y)//2)
PY
); echo "hatırla anahtarı -> $c" >> "$OUT/steps.txt"; adb shell input tap $c; shot 31-hatirla-acik 2; tap "İzin ver"; sleep 2; w not; shot 32-gelen-not 2
adb shell input keyevent BACK; demo web-stop; sleep 3; demo web; sleep 6; w kodsuz; shot 33-tanindi 1; shot 34-tanindi-sonra 6; demo web-stop; sleep 1
echo "ad: $(adb shell ping -c1 -W2 androp.local 2>&1 | head -1)" >> "$OUT/steps.txt"
# Metin, klasör ve çoklu ekranları; tarayıcıdan paylaşma.
adb shell am start -n $PKG/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://androp.app/tarif" >/dev/null 2>&1; shot 40-link-paylas 4; tap "Vazgeç"
tap "Metin, bağlantı ya da pano"; shot 41-metin 4; adb shell input keyevent BACK; sleep 1
for m in note note-done folder folder-offer group group-end; do demo $m; shot 42-$m 4; done; demo group-close; sleep 1
( adb shell screenrecord --time-limit 14 /sdcard/yeni.mp4 ) & sleep 1; demo note; sleep 6; demo folder; sleep 6; wait; adb pull /sdcard/yeni.mp4 "$OUT/yeni.mp4" >/dev/null 2>&1
demo search-6; sleep 3; tap "Birden çok kişiye gönder"; sleep 1; for n in "Sadullah" "SM-X520" "Huawei Y7"; do tap "$n"; done; shot 43-kisi-sec 2; tap "3 kişiye gönder"; shot 44-dosya-sec 4; tap "Dosya"; shot 45-dosya-klasor-metin 2; adb shell input keyevent BACK; sleep 1
demo store; sleep 3; echo "KLASÖR içerik: $(adb shell cat /sdcard/Android/data/$PKG/files/klasor.txt | tr '\r\n' ' |')" >> "$OUT/steps.txt"; echo "KLASÖR düzen: $(adb shell find /sdcard/Download/Androp -type f | sort | tr '\r\n' '  ')" >> "$OUT/steps.txt"
demo inbox; sleep 3
demo self; for n in $(seq 200); do sleep 5; adb shell cat /sdcard/Android/data/$PKG/files/sinama.txt 2>/dev/null | grep -q BİTTİ && break; done; adb shell cat /sdcard/Android/data/$PKG/files/sinama.txt | tr -d '\r' | sed 's/^/MOTOR /' >> "$OUT/steps.txt"
( adb shell screenrecord --time-limit 14 /sdcard/guncelle.mp4 ) & sleep 1; demo update-offer; shot 50-guncelle 3; demo update-half; shot 51-doluyor 3; demo update-ready; shot 52-kur 3; wait; adb pull /sdcard/guncelle.mp4 "$OUT/guncelle.mp4" >/dev/null 2>&1; demo update-close; sleep 1
tap "Ayarlar"; adb shell input swipe 500 1700 500 500 300; shot 53-ayarlar-surum 2; tap "Paylaş"
# Uygulama kapalıyken görünme: hizmet ana ekrandayken de çalışmalı.
demo back; sleep 3; adb shell input keyevent HOME; sleep 4; adb shell cmd statusbar expand-notifications; shot 70-gorunur-bildirim 3; adb shell cmd statusbar collapse
echo "ARKA: hizmet=$(adb shell dumpsys activity services $PKG | grep -A25 StandbyService | grep -c 'isForeground=true') kısayol=$(adb shell dumpsys shortcut | grep -c 'id=peer-deneme')" >> "$OUT/steps.txt"
adb shell am kill $PKG; sleep 3; echo "ARKA kill sonrası pid=$(adb shell pidof $PKG)" >> "$OUT/steps.txt"
adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 4
adb shell am start -n $PKG/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "merhaba" --es android.intent.extra.shortcut.ID peer-deneme01 >/dev/null 2>&1; shot 71-dogrudan-paylas 3; tap "Vazgeç"
demo intro; shot 72-tanitim 4; tap "Kapat"; ( adb shell screenrecord --time-limit 6 /sdcard/her.mp4 ) & sleep 1; adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity -a android.intent.action.MAIN -c android.intent.category.LAUNCHER >/dev/null 2>&1; wait; adb pull /sdcard/her.mp4 "$OUT/her.mp4" >/dev/null 2>&1
adb shell cmd locale set-app-locales $PKG --locales en; sleep 2; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; shot 80-en-share 5; tap "Received"; shot 81-en-inbox 2; tap "Devices"; shot 82-en-devices 2; tap "Settings"; shot 83-en-settings 2; demo folder-offer; shot 84-en-offer 3; demo done; shot 85-en-done 4; demo intro; shot 86-en-intro 4
adb shell cmd locale set-app-locales $PKG --locales tr; sleep 2; adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity >/dev/null 2>&1; sleep 4
demo search-empty; sleep 1; tap "Cihazlar"; shot 46-cihazlar-hatirlanan 3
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
for m in active paused full lost; do adb shell am start -n $PKG/.MainActivity --es androp_demo $m >/dev/null 2>&1; shot 13-akis-$m 4; done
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
for v in 1.9.1 2.0.0 2.1.0; do
  curl -sfL -o /tmp/$v.apk "https://github.com/mitturkeyhack/Androp/raw/yayin/apk/Androp-$v.apk"
  r=$(adb install -r /tmp/$v.apk 2>&1 | tail -1)
  adb logcat -c; adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8
  echo "GÜNCELLEME $v: $r | pid=$(adb shell pidof $PKG) | çökme=$(adb logcat -d | grep -c 'FATAL EXCEPTION')" >> "$OUT/steps.txt"
done
# Uygulama kendini günceller mi: eski kodlu imzalı sürüm, deneme duyurusundan yenisini indirip kurar.
adb uninstall $PKG >/dev/null 2>&1
curl -sfL -o /tmp/deneme.apk "https://raw.githubusercontent.com/mitturkeyhack/Androp/yayin/deneme/Androp-deneme.apk" && adb install -r -g /tmp/deneme.apk >/dev/null 2>&1
adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow; adb logcat -c
kod(){ adb shell dumpsys package $PKG | grep -m1 -o 'versionCode=[0-9]*'; }
once=$(kod); adb shell am start -W -n $PKG/.MainActivity >/dev/null 2>&1; sleep 5; tap "İzin ver ve başla"; sleep 10; shot 60-kendini-guncelle 1
tap "İndir"; sleep 1; shot 61-iniyor 0; for n in $(seq 12); do sleep 4; _tap "Kur" quiet; sleep 4; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml | grep -q 'text="Update"' && break; done
shot 62-sistem-onayi 1; tap "Update"; for n in $(seq 15); do sleep 3; [ "$(kod)" != "$once" ] && break; done
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 8; shot 63-guncellendi 1; adb shell cmd locale set-app-locales $PKG --locales en; sleep 1
echo "KENDİNİ GÜNCELLEME: $once -> $(kod) | pid=$(adb shell pidof $PKG) | çökme=$(adb logcat -d | grep -c 'FATAL EXCEPTION')" >> "$OUT/steps.txt"
exit 0
