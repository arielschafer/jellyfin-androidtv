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
k(O);time.sleep(3);sh('input text http://10.0.2.2:8096');time.sleep(1);shot('servidor');k('ENTER');shot('conectando',10)
print(re.findall(r'(?:text|resource-id)="([^"]+)"',dump())[:40],flush=True)
if 'id/username' not in dump():
    k(O);shot('usuarios',4)
    print(re.findall(r'(?:text|resource-id)="([^"]+)"',dump())[:40],flush=True)
if 'use_credentials' in dump() and 'id/username' not in dump(): tap('id/use_credentials')
x=dump();print(re.findall(r'(?:text|resource-id)="([^"]+)"',x)[:40],flush=True)
if 'id/username' in x:
    pass
    tap('id/confirm"',tries=2)
shot('entrando',10);shot('inicio',8)
sh(f'am force-stop {PK}');k('HOME',L,R,w=1);print(sh(f'am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -n {PK}/org.jellyfin.androidtv.ui.startup.StartupActivity'));shot('frio',9);shot('frio2',14)
F=lambda:[tuple(map(int,re.search(r'bounds="\[(\d+),(\d+)\]',x).groups())) for x in re.findall(r'<node [^>]*focused="true"[^>]*>',dump())]
L_=lambda t:print('LOG '+t,re.findall(r'(?:TrailerFrag[^:]*: |CONSOLE|START u0).{0,230}',a('logcat','-d').decode(errors='replace'))[-14:],flush=True)



k(R,w=1);k(L,L,w=.6);k(O,w=2);shot('gustos',10);k(B,w=2)
k(U,U,U,w=.5);k(*[R]*8,w=.6);k(O,w=3);shot('perfiles',1);k(R,R,R,w=.6);k(O,w=1);shot('juntos',1);k(L,L,w=.6);k(O,w=1);shot('marcados',1);k(D,w=.8);shot('continuar',1);k(O,w=2);shot('inicio2',12)
k(U,U,U,w=.5);shot('menu',1);k(D,w=1);shot('fila',2);k(O,w=2);shot('ficha',6);k(O,w=2);sh('sleep 45');k(L,w=1);sh('sleep 5');k(U,w=.3);shot('controles',.3);k(D,w=.5);shot('controles2',.5);sh('input keyevent CAPTIONS');shot('menuaudio',2);k(B,w=2);sh('sleep 40');k(B,w=1.5)
if 'mCurrentFocus' and 'Continuar' in dump(): k(O)
k(B,w=2) if 'Casa' not in dump() else None
k(B,w=2) if 'Descargando' not in dump() else None
shot('fin',4)
import urllib.request as ur,json as js
t=open('/tmp/jt').read()
def J(c): return js.loads(ur.urlopen(ur.Request('http://127.0.0.1:8096'+c,headers={'Authorization':f'MediaBrowser Client="p", Device="p", DeviceId="p", Version="1", Token="{t}"'})).read())
for u in J('/Users'):
    for it in J('/Items?recursive=true&includeItemTypes=Movie&userId='+u['Id'])['Items']: d=it['UserData'];print('LOG',u['Name'],it['Name'],d.get('PlaybackPositionTicks'),d.get('Played'),d.get('LastPlayedDate'),flush=True)
k(U,U,U,w=.5);k(*[R]*5,w=.6);shot('antes',1);k(O,w=3);shot('panel',4);k(D,w=.6);shot('panel2',1);k(R,w=.6);k(O,w=2);shot('panel3',2);k(D,D,D,D,w=.6);shot('panel4',1);k(B,w=1)
print('LOG',re.findall(r'TRADUCTOR.*(?:largo|error).*',a('logcat','-d').decode(errors='replace'))[-40:],flush=True)
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|TrailerFrag|chromium|TRADUCTOR|Casa|Catalogo| E ',l))[-60000:])
