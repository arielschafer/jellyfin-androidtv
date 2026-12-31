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
import json,urllib.request as u
def api(c,m='GET'): return u.urlopen(u.Request('http://127.0.0.1:8096'+c,method=m,headers={'Authorization':'MediaBrowser Token="'+open('/tmp/jt').read().strip()+'"'}),timeout=20).read()
for v in range(24):
    try:
        n=json.loads(api('/Items?recursive=true&includeItemTypes=Movie'))['TotalRecordCount']
        if n>=4: break
        if v%6==0: api('/Library/Refresh','POST')
    except Exception as e: n=repr(e)
    time.sleep(5)
print('LOG peliculas',n,flush=True)
apk=[f'{d}/{f}' for d,_,fs in os.walk('app/build/outputs/apk/release') for f in fs if f.endswith('.apk')][0]
print(a('install','-r','-g',apk,t=300))
print(a('root'));time.sleep(4);D_=f'/data/data/{PK}'
sh(f'mkdir -p {D_}/no_backup');open('/tmp/casa.json','w').write('{"url":"http://10.0.2.2:8123","refresh_token":"r"}');a('push','/tmp/casa.json',f'{D_}/no_backup/casa.json')
print(sh(f'chown -R $(stat -c %U:%G {D_}) {D_}/no_backup; restorecon -R {D_}; ls -laR {D_}/no_backup; cat {D_}/no_backup/casa.json'))
sh(f'cmd locale set-app-locales {PK} --locales es-AR')
sh(f'monkey -p {PK} -c android.intent.category.LEANBACK_LAUNCHER 1');shot('arranque',12)
tap('Ingrese direcci');time.sleep(2);sh('input text http://10.0.2.2:8096');time.sleep(1);shot('servidor');k('ENTER');shot('conectando',10)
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
print('LOG entro',re.findall(r'(?:text|content-desc)="([^"]+)"',dump())[:30],flush=True)
F=lambda:[tuple(map(int,re.search(r'bounds="\[(\d+),(\d+)\]',x).groups())) for x in re.findall(r'<node [^>]*focused="true"[^>]*>',dump())]
L_=lambda t:print('LOG '+t,re.findall(r'(?:TrailerFrag[^:]*: |CONSOLE|START u0).{0,230}',a('logcat','-d').decode(errors='replace'))[-14:],flush=True)



T=lambda:[x for x in re.findall(r'(?:text|content-desc)="([^"]+)"',dump())]
def nom(): return [x for x in T() if x in ('Game of Thrones','The Simpsons','Los Simpson','Dune','Interstellar','Origen','Solo en casa','Home Alone',"Grey's Anatomy",'Dune: Part Two')]
sh('settings put secure immersive_mode_confirmations confirmed')
if any('Quién' in x for x in T()): k(O);time.sleep(8)
if 'Omitir' in T(): tap('"Omitir"');time.sleep(8)
shot('home',4);print('LOG home',T()[:40],flush=True)
def arrancar(n):
    sh(f'am force-stop {PK}');sh('input keyevent HOME');time.sleep(3)
    p=S.Popen(['adb','shell',f'screenrecord --size 1280x720 --time-limit 14 /sdcard/{n}.mp4']);time.sleep(1)
    sh(f'monkey -p {PK} -c android.intent.category.LEANBACK_LAUNCHER 1');p.wait(40);time.sleep(2)
    a('pull',f'/sdcard/{n}.mp4',f'salida/{n}.mp4');shot('tras-'+n,1);print('LOG',n,T()[:20],flush=True)
arrancar('intro1')
shot('launcher',0);sh('input keyevent HOME');shot('launcher',5)
sh(f'monkey -p {PK} -c android.intent.category.LEANBACK_LAUNCHER 1');time.sleep(9)
if any('Quién' in x for x in T()): k(O);time.sleep(6)
for v in range(16):
    k(D,w=1.2);t=T();print('LOG fila',t[:12],flush=True)
    if any('otros países' in x for x in t): shot('netflix',1)
shot('filas',2)
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|TrailerFrag|chromium|TRADUCTOR|Casa|Catalogo|intro|MediaPlayer| E ',l))[-60000:])
