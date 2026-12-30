import sys,re,xml.etree.ElementTree as E
k=E.parse('/tmp/ui.xml').getroot(); w=sys.argv[2] if len(sys.argv)>2 else ''
nodes=[n for n in k.iter('node') if n.get('package')=='com.erkamyazilim.androp']
ust={c:p for p in k.iter() for c in p}
ad=lambda n:(n.get('text') or '')+(n.get('content-desc') or '')
kutu=lambda n:list(map(int,re.findall(r'-?\d+',n.get('bounds'))))
H=max(kutu(n)[3] for n in k.iter('node')); W=max(kutu(n)[2] for n in k.iter('node'))
if sys.argv[1]=='adsiz':
    t=[n for n in nodes if n.get('clickable')=='true' or n.get('checkable')=='true']
    # Kaydırınca kenarda yarım kalan satırın yazısı ekran dışında kalır; o sayılmaz.
    ust_y=min([kutu(n)[1] for n in nodes if n.get('scrollable')=='true'],default=0)
    t=[n for n in t if kutu(n)[3]-kutu(n)[1]>=90 and not 0<kutu(n)[1]<ust_y and kutu(n)[1]>=0]
    b=[n.get('bounds') for n in t if not any(ad(c).strip(' ×✕') for c in n.iter('node'))]
    print(('KALDI' if b or not t else 'GEÇTİ')+f' {w}: {len(t)} dokunulan, {len(b)} adsız {" ".join(b[:8])}')
elif sys.argv[1]=='sekme':
    r=[]
    for n in nodes:
        if ad(n)!=w: continue
        while n is not None and n.tag=='node' and n.get('clickable')!='true' and n.get('selected')!='true': n=ust.get(n)
        if n is not None and n.tag=='node': r.append(n.get('selected'))
    print(('GEÇTİ' if 'true' in r else 'KALDI')+f' seçili söyleniyor "{w}": {r}')
elif sys.argv[1]=='anahtar':
    u=min([kutu(n)[1] for n in nodes if n.get('scrollable')=='true'],default=0); t=[n for n in nodes if n.get('checkable')=='true' and kutu(n)[3]-kutu(n)[1]>=90 and kutu(n)[1]>=u]; b=[n for n in t if not any(ad(c) for c in n.iter('node'))]
    print(('GEÇTİ' if t and not b else 'KALDI')+f' anahtarlar: {len(t)}, adsız {len(b)}')
elif sys.argv[1] in('yer','tam'):
    c=[n for n in nodes if ad(n)==w] or [n for n in nodes if w in ad(n)]
    if not c: print('' if sys.argv[1]=='yer' else 'yok'); sys.exit()
    n=c[-1] if sys.argv[1]=='yer' else c[0]
    x,y,X,Y=kutu(n)
    if sys.argv[1]=='yer': print((x+X)//2,(y+Y)//2)
    else:
        while n is not None and n.tag=='node' and n.get('clickable')!='true' and n.get('checkable')!='true': n=ust.get(n)
        x2,y2,X2,Y2=kutu(n) if n is not None and n.tag=='node' else (x,y,X,Y)
        print('evet' if Y2-y2>105 and y>=0 and Y<=H-8 and Y2<=H and Y-y>12 else f'kutu {x2},{y2},{X2},{Y2} ekran {W}x{H}')
