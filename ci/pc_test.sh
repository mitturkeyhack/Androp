#!/usr/bin/env bash
# Gerçek bilgisayar uygulaması ile Android sanal telefonu: iki yönde aktarım, yarıda kesip sürdürme.
set -u; APK=$1; PKG=com.erkamyazilim.androp; OUT=$PWD/ci-out; mkdir -p $OUT; S=$ANDROID_HOME; export PATH=$S/emulator:$S/platform-tools:$S/cmdline-tools/latest/bin:$PATH
export ANDROID_AVD_HOME=$HOME/.android/avd; mkdir -p $ANDROID_AVD_HOME
echo no | avdmanager create avd -f -n c1 -k "system-images;android-36;google_apis;x86_64" -d pixel_6 >/dev/null 2>&1
emulator -avd c1 -no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim -memory 3072 -cores 3 -partition-size 6000 > $OUT/emu.txt 2>&1 &
timeout 240 adb wait-for-device; for i in $(seq 100); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 4; done; sleep 60
adb install -r -g $APK | tail -1; adb shell svc wifi enable; adb shell svc bluetooth enable; adb shell cmd location set-location-enabled true
adb emu redir add udp:47811:47811; adb logcat -G 8M; adb logcat -c
yaz(){ echo "$*" | tee -a $OUT/steps.txt; }
APP=$(find desktop/build/compose/binaries/main/app -path '*bin/Androp' | head -1); export ANDROP_ADB=$(which adb) ANDROP_ADRES=127.0.0.1 XDG_CONFIG_HOME=$PWD/cfg; mkdir -p cfg
go(){ adb shell am start -n $PKG/.MainActivity --es androp_demo $1 >/dev/null 2>&1; }
mkdir -p veri/klasor/alt; head -c 400000000 /dev/urandom > veri/Buyuk.bin; head -c 900000000 /dev/urandom > veri/Yarim.bin; for i in $(seq 300); do head -c $((i*400)) /dev/urandom > veri/klasor/alt/k$i.txt; done
go pair-take-pc; sleep 12
bak(){ # dosya
  a=$(sha256sum "veri/$1" | cut -c1-64); b=$(adb shell "sha256sum '/sdcard/Download/Androp/$(basename $1)' 2>/dev/null" | cut -c1-64); [ "$a" = "$b" ] && yaz "GEÇTİ $1 aynı" || yaz "KALDI $1 $a $b"; }
yaz "== bilgisayardan telefona"; timeout 240 $APP --sinama-gonder veri/Buyuk.bin 2>&1 | grep -E 'GÖNDER|Exception|Aktarım' | head -5 | tee -a $OUT/steps.txt; bak Buyuk.bin; sleep 8
(sleep 9; adb shell top -b -n 2 -d 4 -m 9 -o %CPU,ARGS | tail -11 > $OUT/top-acik.txt) &
timeout 240 $APP --sinama-gonder veri/klasor 2>&1 | tail -1 | tee -a $OUT/steps.txt; sleep 8; yaz "klasör: $(adb shell 'find /sdcard/Download/Androp -name "k*.txt" | wc -l' | tr -d '\r') / 300"
adb logcat -d -s AndropPaket:D | grep -o "dosya=.*" | sed "s/^/paket /" >> $OUT/steps.txt
# Aynı iş ekran kapalıyken: çizim durunca hızlanıyorsa yavaşlık test bilgisayarının işlemcisindendir.
mkdir -p veri/klasor2/alt; for i in $(seq 300); do head -c $((i*400)) /dev/urandom > veri/klasor2/alt/z$i.txt; done; adb logcat -c
(for i in $(seq 40); do adb logcat -d -s AndropPaket:D | grep -q dosya= && break; sleep .5; done; adb shell input keyevent HOME; sleep 2; adb shell top -b -n 2 -d 3 -m 9 -o %CPU,ARGS | tail -11 > $OUT/top-arka.txt) &
timeout 240 $APP --sinama-gonder veri/klasor2 2>&1 | tail -1 | tee -a $OUT/steps.txt; sleep 8; adb logcat -d -s AndropPaket:D | grep -o "dosya=.*" | sed "s/^/arkada paket /" >> $OUT/steps.txt; go pair-take-pc; sleep 6
yaz "== yarıda kesip sürdürme"; timeout -s KILL 7 $APP --sinama-gonder veri/Yarim.bin; sleep 3; adb logcat -d -s CIFT:I | tail -2 >> $OUT/steps.txt
timeout 300 $APP --sinama-gonder veri/Yarim.bin 2>&1 | tail -3 | tee -a $OUT/steps.txt; bak Yarim.bin
yaz "== telefondan bilgisayara"; adb shell am force-stop $PKG; sleep 2; ($APP --sinama-al > $OUT/al.txt 2>&1 &); go pair-send-pc
for i in $(seq 80); do adb logcat -d -s CIFT:I | grep -q "pair-send-pc BİTTİ" && break; sleep 5; done; cat $OUT/al.txt >> $OUT/steps.txt
adb logcat -d -v time -s CIFT:I | grep CIFT | sed 's/I\/CIFT[^:]*: //' >> $OUT/steps.txt; adb logcat -d -v time > $OUT/logcat.txt; adb exec-out screencap -p > $OUT/ekran.png
grep -hE "FATAL EXCEPTION|ANR in $PKG" -A12 $OUT/logcat.txt | head -40 >> $OUT/steps.txt; exit 0
