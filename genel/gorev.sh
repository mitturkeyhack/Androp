#!/bin/bash
# Yönetici tarafı: görevi köprüye yollar, cevabı bekler. Deponun klasöründe çalıştır.
# Kullanım: bash gorev.sh NO DAL plan|accept-edits|bilgi MODEL istek.txt [bekleme sn]   -> /tmp/sonuc/NO.md
# NO her görevde yeni olmalı; yalnızca küçük harf, rakam ve tire.
[ $# -ge 5 ] && [[ "$1" =~ ^[a-z0-9-]+$ ]] && [ -f "$5" ] || { sed -n 2,4p "$0"; exit 1; }
I=$(realpath "$5"); U=$(git remote get-url origin) || exit 1; T=$(mktemp -d); cd "$T"; git init -q -b g
{ echo "NO: $1"; echo "DAL: $2"; echo "MOD: $3"; echo "MODEL: $4"; echo; cat "$I"; } > gorev.md
git add .; git -c user.name=yonetici -c user.email=yonetici@users.noreply.github.com commit -qm "Görev $1"; git push -q -f "$U" g:refs/heads/antigravity/gorev || { echo "GÖNDERİLEMEDİ"; exit 1; }
mkdir -p /tmp/sonuc; O=/tmp/sonuc/$1.md
for i in $(seq $(( ${6:-300}/8 + 1 ))); do git fetch -q "$U" antigravity/sonuc 2>/dev/null && git show FETCH_HEAD:$1.md > $O 2>/dev/null && { cat $O; exit 0; }; sleep 8; done
rm -f $O; echo "ZAMAN AŞIMI: Codespace açık mı, köprü çalışıyor mu?"; exit 1
