import sys,socket,time,http.client
s,ip=sys.argv[1:3]; P=8899
def iste(yol,govde=None):
    c=http.client.HTTPConnection(ip,P,timeout=15); c.request('POST' if govde is not None else 'GET',yol,govde,{'X-Androp':'1'}); r=c.getresponse(); r.read(); return r.status
try:
    if s=='ayrac':
        k=[]
        for b in(b'[',b'{"a":',b'[{"a":'):
            try: k.append(iste('/api/hello',b*(250000//len(b))))
            except Exception as e: k.append(type(e).__name__)
            time.sleep(1)
        son=iste('/'); print(('iyi' if k==[400]*3 and son==200 else 'kötü'),k,'sonra',son)
    elif s=='ses':
        u=socket.socket(socket.AF_INET,socket.SOCK_DGRAM)
        for i in range(6000):
            u.sendto(('ANDROP-AG-1\nq\n%08d\nSel %d\n1\npc\n0\n\n'%(i,i)).encode(),(ip,47811))
            if i%50==0: u.sendto(bytes(range(256))*4,(ip,47811)); time.sleep(.005)
        time.sleep(2); t=time.time(); son=iste('/'); print('iyi' if son==200 and time.time()-t<5 else 'kötü','6000 sahte ses, sonra',son)
    else:
        tut=[]
        for i in range(60):
            try: x=socket.create_connection((ip,P),timeout=5); tut.append(x)
            except OSError: pass
        time.sleep(1); acik=0
        for x in tut:
            x.settimeout(.05)
            try: acik+= x.recv(1)!=b''
            except socket.timeout: acik+=1
            except OSError: pass
        for x in tut: x.close()
        time.sleep(2); son=iste('/'); print('iyi' if acik<=17 and son==200 else 'kötü',f'60 sessiz bağlantıdan {acik} tutuldu, sonra',son)
except Exception as e: print('kötü',type(e).__name__,e)
