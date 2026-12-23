#!/bin/bash
# Antigravity'ye Google ile giriş. Kod ekranda görünmez, dosyaya yazılmaz.
export PATH="$HOME/.local/bin:$PATH" AGY_CLI_DISABLE_AUTO_UPDATE=true; umask 077
agy login --status >/dev/null 2>&1 && { clear; echo "TAMAM - zaten giris yapilmis"; exit 0; }
pkill -f 'agy login' ; pkill -f 'sleep 2999'; F=$HOME/.kodyolu; rm -f "$F"; mkfifo "$F"
sleep 2999 > "$F" & agy login --no-browser < "$F" > "$HOME/.giris.txt" 2>&1 & P=$!
for i in $(seq 40); do grep -q 'state=' "$HOME/.giris.txt" && break; sleep .5; done
clear; grep -o 'https://accounts[^ ]*' "$HOME/.giris.txt"; printf '\n\n  KODU BURAYA\n  YAPISTIR,\n  ENTER A BAS\n\n  > '
read -rs K; echo; echo; [ -n "$K" ] && echo "  ${#K} harf alindi, bekle..." || echo "  Bos geldi"
printf '%s\n' "$K" > "$F"; unset K
for i in $(seq 40); do kill -0 $P 2>/dev/null || break; sleep .5; done
echo; agy login --status >/dev/null 2>&1 && echo "  *** TAMAM ***" || { echo "  *** OLMADI ***"; grep -v 'http' "$HOME/.giris.txt" | tail -4; }
pkill -f 'sleep 2999'; rm -f "$F"
