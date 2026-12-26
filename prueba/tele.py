import subprocess as S,time,re,os
os.makedirs('salida',exist_ok=True);N=[0]
PK='org.jellyfin.androidtv.debug'
def a(*c,t=60):
    try: return S.run(['adb',*c],capture_output=True,timeout=t).stdout
    except S.TimeoutExpired: return b''
def sh(c): return a('shell',c).decode(errors='replace')
def shot(n,w=2.5):
    time.sleep(w);N[0]+=1;open(f'salida/{N[0]:02d}-{n}.png','wb').write(a('exec-out','screencap','-p'));print('foto',n,flush=True)
def k(*q,w=.7):
    for x in q: sh('input keyevent '+x);time.sleep(w)
U,D,L,R,O,B='DPAD_UP','DPAD_DOWN','DPAD_LEFT','DPAD_RIGHT','DPAD_CENTER','BACK'
def dump():
    sh('uiautomator dump /sdcard/d.xml');return sh('cat /sdcard/d.xml')
def tap(pat,n=0,tries=6):
    for _ in range(tries):
        m=[x for x in re.findall(r'<node [^>]*>',dump()) if re.search(pat,x)]
        if len(m)>n:
            x1,y1,x2,y2=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',m[n]).groups());sh(f'input tap {(x1+x2)//2} {(y1+y2)//2}');time.sleep(2);return True
        time.sleep(2)
    print('no está',pat,flush=True);print(re.findall(r'(?:text|resource-id)="([^"]+)"',dump())[:40],flush=True);return False
apk=[f'{d}/{f}' for d,_,fs in os.walk('app/build/outputs/apk/debug') for f in fs if f.endswith('.apk')][0]
print(a('install','-r','-g',apk,t=300))
sh(f'run-as {PK} mkdir -p no_backup shared_prefs')
sh(f"""run-as {PK} sh -c 'echo "{{\\"url\\":\\"http://10.0.2.2:8123\\",\\"refresh_token\\":\\"r\\"}}" > no_backup/casa.json'""")
print(sh(f'run-as {PK} cat no_backup/casa.json'))
sh(f'cmd locale set-app-locales {PK} --locales es-AR')
sh(f'monkey -p {PK} -c android.intent.category.LEANBACK_LAUNCHER 1');shot('arranque',12)
k(O);time.sleep(3);sh('input text https://demo.jellyfin.org/stable');time.sleep(1);shot('servidor');k('ENTER');shot('conectando',10)
print(re.findall(r'(?:text|resource-id)="([^"]+)"',dump())[:40],flush=True)
if 'id/username' not in dump():
    k(O);shot('usuarios',4)
    print(re.findall(r'(?:text|resource-id)="([^"]+)"',dump())[:40],flush=True)
if 'use_credentials' in dump() and 'id/username' not in dump(): tap('id/use_credentials')
x=dump();print(re.findall(r'(?:text|resource-id)="([^"]+)"',x)[:40],flush=True)
if 'id/username' in x:
    if 'text="demo"' not in x: tap('id/username"');sh('input text demo');time.sleep(1);k(B,w=2)
    tap('id/confirm"',tries=2)
shot('entrando',10);shot('inicio',8)
sh(f'am force-stop {PK}');k('HOME',L,R,w=1);print(sh(f'am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -n {PK}/org.jellyfin.androidtv.ui.startup.StartupActivity'));shot('frio',9);shot('frio2',14)
F=lambda:[tuple(map(int,re.search(r'bounds="\[(\d+),(\d+)\]',x).groups())) for x in re.findall(r'<node [^>]*focused="true"[^>]*>',dump())]
for i in range(3): k(U,w=.5)
k(R);k(O);shot('series',9)
k(O);time.sleep(6);k(D);k(O);shot('episodios',7);k(D);shot('episodios-d',1.5);k(D,D,D,D,D);shot('episodios-6',2);k(L);shot('temporadas',1.5);k(D);shot('temporadas-d',4);k(R);shot('lista-2',2);k(D,D);shot('lista-2d',2);k(B);shot('vuelta-ficha',3);k(B);shot('vuelta-series',4)
k(D);shot('fila-nube',2);k(O);time.sleep(5);k(D);k(O);shot('episodios-nube',7);k(R);k(D,D);shot('episodios-nube-d',2);k(L);k(D,D);shot('t3',4);k(D);shot('t4',4);k(D);shot('trailers',3);k(R);k(O);shot('trailer',7);shot('trailer2',8)
print(re.findall(r'(?:Trailer|YouTube|chromium).*',a('logcat','-d').decode(errors='replace'))[-12:],flush=True)
k(B);shot('vuelta-epi',3);k(B);shot('v1',3);k(B);shot('vuelta',4)
k(*[R]*26,w=.12);shot('vermas',2);k(O);shot('vertodo',8);k(D,D,R);shot('vertodo-d',2);k(B);shot('vuelta-vm',4)
for i in range(4): k(U,w=.4)
k(L,L,L);k(O);shot('buscar',7);k(R,R);k(O);shot('letra',5)
0 and print(re.findall(r'TRADUCTOR.*largo.*',a('logcat','-d').decode(errors='replace'))[-40:],flush=True)
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|TrailerFrag|chromium|TRADUCTOR|Casa|Catalogo| E ',l))[-60000:])
