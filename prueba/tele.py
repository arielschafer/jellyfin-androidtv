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
apk=[f'{d}/{f}' for d,_,fs in os.walk('app/build/outputs/apk/release') for f in fs if f.endswith('.apk')][0]
print(a('install','-r','-g',apk,t=300))
print(a('root'));time.sleep(4);D_=f'/data/data/{PK}'
sh(f'mkdir -p {D_}/no_backup');open('/tmp/casa.json','w').write('{"url":"http://10.0.2.2:8123","refresh_token":"r"}');a('push','/tmp/casa.json',f'{D_}/no_backup/casa.json')
print(sh(f'chown -R $(stat -c %U:%G {D_}) {D_}/no_backup; restorecon -R {D_}; ls -laR {D_}/no_backup; cat {D_}/no_backup/casa.json'))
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
L_=lambda t:print('LOG '+t,re.findall(r'(?:TrailerFrag[^:]*: |CONSOLE|START u0).{0,230}',a('logcat','-d').decode(errors='replace'))[-14:],flush=True)



for i in range(3): k(U,w=.4)

sh(f'am force-stop {PK}');time.sleep(1);sh(f'am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -n {PK}/org.jellyfin.androidtv.ui.startup.StartupActivity')
S.Popen(['adb','shell','screenrecord --time-limit 9 --size 1280x720 --bit-rate 6000000 /sdcard/p.mp4']);time.sleep(12);a('pull','/sdcard/p.mp4','salida/p.mp4')
shot('inicio',4)
for n in range(5): k(D,w=1.3);shot('r%d'%n,1.5)
k(R,w=.5);shot('sel',1.5)
for i in range(6): k(U,w=.6)
k(D,w=1);sh('input keyevent --longpress DPAD_CENTER');shot('menu',2);k(D,D,w=.6);k(O);shot('quitado',5)
k(D,w=1);k(O);shot('ficha',4);shot('fichavideo',7);k(D,D,D,w=.8);shot('fichaabajo',3);k(D,w=1);shot('elenco',2.5);k(R,R,w=.6);shot('elenco2',1);k(U,U,U,w=.9);shot('volver',2);k(U,U,w=.6);shot('iconos',1);k(R,R,w=.5);k(O);shot('gusta',2);k(B,w=3);shot('fin',5)
for i in range(9): k(U,w=.4)
for i in range(7): k(R,w=.4)
shot('sorpresa',1);k(O);shot('sorpresa2',8)
print('LOG',re.findall(r'TRADUCTOR.*(?:largo|error).*',a('logcat','-d').decode(errors='replace'))[-40:],flush=True)
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|TrailerFrag|chromium|TRADUCTOR|Casa|Catalogo| E ',l))[-60000:])
