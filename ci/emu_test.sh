set -u
APK="$1"; PKG=com.erkamyazilim.androp; OUT=ci-out; mkdir -p $OUT; R="$(type -P adb)"; adb(){ timeout 60 "$R" "$@"; }
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done; sleep 40
adb shell settings put global hide_error_dialogs 1; adb shell am force-stop com.google.android.apps.nexuslauncher
bul(){ adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml > /tmp/ui.xml; python3 -c "
import re,sys
for n in re.findall(r'<node [^>]*>',open('/tmp/ui.xml',encoding='utf-8').read()):
    if 'text=\"'+sys.argv[1]+'\"' in n:
        x,y,X,Y=map(int,re.search(r'bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',n).groups()); print((x+X)//2,(y+Y)//2); break" "$1"; }
tap(){ c=$(bul "$1"); [ -n "$c" ] && adb shell input tap $c; }
ver(){ adb shell dumpsys package $PKG | grep -m1 -o 'versionCode=[0-9]*'; }
yazi(){ python3 -c "
import re;t=open('/tmp/ui.xml',encoding='utf-8').read();print(' | '.join(x for x in re.findall(r'text=\"([^\"]+)\"',t))[:300])"; }
if [ "${VARYANT%%-*}" = eski ]; then curl -sfL -o /tmp/k.apk https://raw.githubusercontent.com/mitturkeyhack/Androp/yayin/deneme/Androp-deneme.apk; else cp "$APK" /tmp/k.apk; fi
adb install -g -r /tmp/k.apk; adb shell cmd locale set-app-locales $PKG --locales tr; adb shell appops set $PKG REQUEST_INSTALL_PACKAGES allow
o=$(ver); adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 6; tap "İzin ver ve başla"; tap "Geç"; sleep 3; adb shell am start -n $PKG/.MainActivity --es androp_demo inbox > /dev/null; sleep 12
tap "İndir"; b=$(date +%s); for n in $(seq 30); do sleep 2; [ "$VARYANT" != "${VARYANT#yeni}" ] && adb shell "run-as $PKG ls -l cache/update; run-as $PKG sh -c 'sha256sum cache/update/*'" 2>&1 | tr '\n' ' ' >> $OUT/dosya.txt; bul Kur >/dev/null; if grep -qE 'text="Kur"|doğrulan' /tmp/ui.xml; then break; fi; done
echo "$(( $(date +%s)-b )) sn: $(yazi)" >> $OUT/steps.txt; adb exec-out screencap -p > $OUT/1.png
tap "Kur"; sleep 8; tap "Update"; sleep 25; echo "$o -> $(ver)" >> $OUT/steps.txt; adb exec-out screencap -p > $OUT/2.png; adb logcat -d > $OUT/log.txt; exit 0
