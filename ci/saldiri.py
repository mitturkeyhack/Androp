"""İstekler cihazdaki hazır nc ile gönderilir: bilgisayar sanal telefonun ağına doğrudan ulaşamaz."""
import sys,subprocess,time
s,ip=sys.argv[1:3]; P=8899
def sh(k,veri=b'',sure=40):
    try: return subprocess.run(['adb','shell','-T',k],input=veri,capture_output=True,timeout=sure).stdout
    except subprocess.TimeoutExpired: return b''
def iste(yol,govde=None):
    h=f"{'GET' if govde is None else 'POST'} {yol} HTTP/1.1\r\nHost: {ip}:{P}\r\nX-Androp: 1\r\nConnection: close\r\n"+(f'Content-Length: {len(govde)}\r\n' if govde is not None else '')
    r=sh(f'nc -w 10 {ip} {P}',h.encode()+b'\r\n'+(govde or b'')); return int(r.split()[1]) if r[:4]==b'HTTP' else 0
ilk=iste('/')
if ilk!=200: print('kötü baştan ulaşılamadı',ilk); sys.exit()
if s=='ayrac':
    k=[]
    for b in(b'[',b'{"a":',b'[{"a":'): k.append(iste('/api/hello',b*(250000//len(b)))); time.sleep(2)
    son=iste('/'); print('iyi' if k==[400]*3 and son==200 else 'kötü',k,'sonra',son)
elif s=='ses':
    betik=r'''i=0; while [ $i -lt 1500 ]; do printf 'ANDROP-AG-1\nq\n%08d\nSel %d\n1\npc\n0\n\n' $i $i; usleep 2000; i=$((i+1)); done | timeout 45 nc -u -w 1 IP 47811 >/dev/null 2>&1; head -c 60000 /dev/urandom | timeout 5 nc -u -w 1 IP 47811 >/dev/null 2>&1; echo tamam'''.replace('IP',ip)
    r=sh(betik,sure=80); t=time.time(); son=iste('/'); d=time.time()-t; print('iyi' if son==200 and b'tamam' in r and d<11 else 'kötü',f'1500 sahte ses {r.strip().decode()}, sonra {son}')
else:
    say=lambda:int(sh(f"cat /proc/net/tcp /proc/net/tcp6 | awk '$4==\"01\" && $2 ~ /:22C3$/' | wc -l") or 0)
    p=subprocess.Popen(['adb','shell','-T',f'i=0; while [ $i -lt 60 ]; do (sleep 14 | nc -w 20 {ip} {P} >/dev/null 2>&1) & i=$((i+1)); done; wait'],stdin=subprocess.DEVNULL)
    time.sleep(7); acik=say(); p.wait(60); time.sleep(3); son=iste('/')
    print('iyi' if 1<=acik<=17 and son==200 else 'kötü',f'60 sessiz bağlantıdan {acik} tutuldu, sonra {son}')
