#!/bin/bash
# Kullanım: bash kopru.sh /workspaces/DEPO
# Köprü: antigravity/gorev dalındaki görevi alır, değiştirilmemiş agy ile çalıştırır, sonucu antigravity/sonuc dalına koyar.
# Görev dosyası: ilk satırlar "NO: ..", "DAL: ..", "MOD: plan|accept-edits|bilgi", "MODEL: .." ; boş satırdan sonrası istek.
export PATH="$HOME/.local/bin:$PATH" AGY_CLI_DISABLE_AUTO_UPDATE=true GIT_TERMINAL_PROMPT=0
R=$(git -C "${1:-.}" rev-parse --show-toplevel) || { echo "Depo klasorunde calistir: bash kopru.sh /workspaces/DEPO"; exit 1; }; W=$HOME/is; S=$HOME/sonuc; cd $R || exit 1
git config --global user.name >/dev/null || git config --global user.name antigravity; git config --global user.email >/dev/null || git config --global user.email antigravity@users.noreply.github.com
son=$(cat ~/.sonno 2>/dev/null); echo "Kopru acik. Kapatma."
gonder(){ sed -i -E 's/[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+/(gizli)/g; s/(ya29|1\/\/)[A-Za-z0-9._-]+/(gizli)/g' ~/cikti.md; rm -rf $S; mkdir -p $S; cp ~/cikti.md $S/$1.md; (cd $S && git init -q -b s && git add . && git commit -qm "Sonuç $1" && git push -q -f "$(git -C $R remote get-url origin)" s:refs/heads/antigravity/sonuc); }
while :; do
  if git fetch -q origin +refs/heads/antigravity/gorev:refs/remotes/origin/ag-gorev 2>/dev/null; then
    G=$(git show origin/ag-gorev:gorev.md); al(){ sed -n "1,/^\$/s/^$1: *//p" <<<"$G" | head -1; }
    no=$(al NO); dal=$(al DAL); mod=$(al MOD); model=$(al MODEL); istek=$(sed '1,/^$/d' <<<"$G")
    if [ -n "$no" ] && [ "$no" != "$son" ] && [[ "$no" =~ ^[a-z0-9-]+$ ]]; then
      echo "$(date +%T) gorev $no"; b=$(date +%s); : > ~/cikti.md
      if [ "$mod" = bilgi ]; then { agy --version; echo '## modeller'; timeout 60 agy models; echo '## kullanim'; timeout 60 agy usage; echo '## ayar'; cat ~/.gemini/antigravity-cli/settings.json; } > ~/cikti.md 2>&1 < /dev/null
      else
        git fetch -q origin "+refs/heads/${dal:-main}:refs/remotes/origin/ag-is"; git worktree remove --force $W 2>/dev/null; rm -rf $W; git worktree prune; git worktree add -q -f -B "antigravity/is-$no" $W origin/ag-is
        (cd $W && timeout 1500 agy ${model:+--model "$model"} --mode "$([ "$mod" = accept-edits ] && echo accept-edits || echo plan)" --sandbox -p "$istek" < /dev/null > ~/cikti.md 2> ~/hata.txt); k=$?
        [ $k = 0 ] || { echo; echo "## çıkış $k"; tail -15 ~/hata.txt; } >> ~/cikti.md
        if [ "$mod" = accept-edits ] && [ -n "$(git -C $W status --porcelain)" ]; then (cd $W && git add -A && git commit -qm "Antigravity: $no" && git push -q -f origin "antigravity/is-$no") && printf '\n## dal: antigravity/is-%s\n' "$no" >> ~/cikti.md; fi
      fi
      printf '\n<!-- %s sn -->\n' "$(( $(date +%s)-b ))" >> ~/cikti.md; gonder "$no" && { son=$no; echo "$no" > ~/.sonno; echo "$(date +%T) bitti $no"; }
    fi
  fi; sleep 12
done
