"""Androp Web'i emülatörde sınar. İstekler cihazdaki hazır nc aracıyla gönderilir, ek program kurulmaz."""
import hashlib, io, json, os, subprocess, sys, time, zipfile
out, host, step = sys.argv[1], sys.argv[2], sys.argv[3]
note = lambda *a: open(f'{out}/steps.txt', 'a').write('WEB ' + ' '.join(map(str, a)) + '\n')
keep = '/tmp/androp-cerez'
cookie = open(keep).read() if os.path.exists(keep) else ''
def call(path, body=None, method=None):
    head = f"{method or ('GET' if body is None else 'POST')} {path} HTTP/1.1\r\nHost: {host}:8899\r\nX-Androp: 1\r\nConnection: close\r\nCookie: {cookie}\r\n"
    if body is not None: head += f'Content-Length: {len(body)}\r\n'
    raw = subprocess.run(['adb', 'shell', '-T', f'nc -w 60 {host} 8899'], input=head.encode() + b'\r\n' + (body or b''), capture_output=True, timeout=150).stdout
    top, _, data = raw.partition(b'\r\n\r\n')
    return (int(top.split()[1]) if top else 0), top.decode(errors='replace'), data
if step == 'hello':
    note('sayfa', call('/')[0], 'ikinci kez', call('/')[0], 'onaysız liste', call('/api/items')[0])
    code, head, data = call('/api/hello', b'{"name":"iPhone"}')
    open(keep, 'w').write(head.split('androp=')[1].split(';')[0].join(['androp=', '']))
    note('kod', json.loads(data)['code'])
elif step == 'to':
    s = json.loads(call('/api/state')[2]); note('durum', s['state'], s['groups'], s['parts'])
    for p in s['parts']:
        code, head, data = call(p['url'])
        if p['url'].startswith('/zip'): z = zipfile.ZipFile(io.BytesIO(data)); note('zip', code, 'bozuk:', z.testzip(), len(z.namelist()), z.namelist()[:3])
        else: note('dosya', code, len(data), p['bytes'])
    code, _, data = call('/t/0'); note('küçük resim', code, len(data), data[:2] == b'\xff\xd8')
    time.sleep(8); note('app store', call('/api/apps')[2].decode())
elif step == 'from':
    film = os.urandom(80_000_000); t = time.time(); r = call('/api/up?name=film.mp4', film); note('yükleme', r[0], r[2].decode(), f'{time.time()-t:.1f} sn')
    for n in (1, 2): note('aynı ad', call('/api/up?name=IMG_0001.png', open(f'/tmp/foto{n}.png', 'rb').read())[2].decode())
    sh = lambda c: subprocess.run(['adb', 'shell', c], capture_output=True, text=True).stdout.split()
    note('klasör', sh('ls /sdcard/Pictures/Androp /sdcard/Movies/Androp'), 'aynı mı:', sh('sha256sum /sdcard/Movies/Androp/film.mp4')[:1] == [hashlib.sha256(film).hexdigest()])
elif step == 'not':
    note('metin', call('/api/note', '{"text":"Tarif burada: https://androp.app/tarif"}'.encode())[0])
elif step == 'kodsuz':
    d = json.loads(call('/api/hello', b'{}')[2]); note('kodsuz bağlanma', d['state'], d.get('known'))
else: note(step, call('/api/state')[0], call('/')[0])
