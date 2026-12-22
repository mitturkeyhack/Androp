P=com.erkamyazilim.androp; adb install -r app/build/outputs/apk/debug/app-debug.apk >/dev/null
adb shell setprop debug.androp.tani $1; adb shell am start -W -n $P/.MainActivity
for i in $(seq 1 24); do sleep 1; m=$(ps -C qemu-system-x86_64-headless -o rss= | tail -1); a=$(timeout 5 adb shell echo ok 2>/dev/null); echo "TANI v$1 sn=$i rss=$m $a"; [ $i = 9 ] || [ $i = 14 ] && adb shell input tap 540 700; [ $i = 5 ] && [ $1 = 5 ] && adb exec-out screencap -p | wc -c; done; exit 0
