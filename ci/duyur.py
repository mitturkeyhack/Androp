"""Duyuru dosyası üretir: python3 ci/duyur.py <apk> <sürüm> <kod> <çıktı.json>. Yalnızca emülatör testi geçen APK için surum.json yazılır."""
import sys,re,json,hashlib,pathlib
apk,name,code,out=sys.argv[1:]
data=pathlib.Path(apk).read_bytes()
text=pathlib.Path(__file__).parent.parent.joinpath('docs/SURUM_NOTLARI.md').read_text('utf-8')
part=re.search(rf'^## {re.escape(name)}\n(.*?)(?=^## |\Z)',text,re.S|re.M).group(1)
en=[l.lstrip('> -').strip()[:90] for l in part.splitlines() if l.startswith('> ')][:3]
notes=[re.split(r'(?<=[.;]) ',l[2:])[0].rstrip('.;')[:90] for l in part.splitlines() if l.startswith('- ')][:3]
pathlib.Path(out).write_text(json.dumps(dict(code=int(code),name=name,size=len(data),sha256=hashlib.sha256(data).hexdigest(),notes=notes,en=en),ensure_ascii=False,indent=1),'utf-8')
print(pathlib.Path(out).read_text('utf-8'))
