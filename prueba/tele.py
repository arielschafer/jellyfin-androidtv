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
shot('home',4);print('LOG home',T()[:40],flush=True);tap('"Series"');time.sleep(5);shot('series',1);print('LOG series',nom());tap('"Game of Thrones"|"Juego de tronos"');time.sleep(3)
if 'Temporada' not in ' '.join(T()): k(O,w=6)
shot('ficha',3);print('LOG ficha',T()[:40])
tap('pisodios');shot('episodios',4);print('LOG episodios',T()[:60])
for _ in range(9):
    k(D,w=1)
    if any('focused="true"' in x and 'Descargar' in x for x in re.findall(r'<node [^>]*>',dump())): break
shot('lista',1);k(O,w=2);print('LOG menu',T()[-14:]);shot('menu',1)
if 'Audio' in T():
    k(U,w=.7);k(O,w=.7);k(U,w=.7);k(R,w=.7);k(U,w=.7);k(R,w=.7);shot('elegido',1);print('LOG elegido',T()[-14:]);k(D,D,D,w=.7);shot('foco',.5);k(O,w=1);shot('pedido',1)
print('LOG casa',[l for l in open('casa.log',errors='replace') if 'PEDIDO' in l][-4:])
print('LOG',re.findall(r'TRADUCTOR.*(?:largo|error).*',a('logcat','-d').decode(errors='replace'))[-40:],flush=True)
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|TrailerFrag|chromium|TRADUCTOR|Casa|Catalogo| E ',l))[-60000:])
