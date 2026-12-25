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
sh(f'monkey -p {PK} -c android.intent.category.LEANBACK_LAUNCHER 1');shot('arranque',12)
tap(r'(?i)text="[^"]*(enter server|address|add server|connect)[^"]*"|entry_input|address');shot('servidor')
sh('input text https://demo.jellyfin.org/stable');time.sleep(1);k('ENTER');shot('conectando',8)
if not re.search('(?i)demo|password|user',dump()): tap(r'(?i)text="connect"')
shot('usuarios',4)
tap(r'(?i)text="demo"',tries=3);shot('login',4)
tap(r'(?i)(password|text="sign in with)',tries=2);shot('login2',2)
if 'username' in dump():
    tap('username');sh('input text demo');k('ENTER','ENTER')
shot('entrando',10);shot('inicio',25)
k(R,R);shot('inicio-derecha');k(D);shot('fila2');k(D,R,R);shot('fila3');k(D);shot('fila4',4);k(R);shot('nube')
k(O);shot('detalle',5);k(O);shot('pedido',4);k(B);shot('vuelta',4)
for i in range(9): k(U,w=.5)
shot('menu');k(R);k(O);shot('series',12)
k(D);shot('series-foco');k(U,U,U);k(R,R,R,R);k(O);shot('panel',5);k(D,D);k(R);shot('panel-aire',3);k(B)
k(B);shot('atras',5)
# reproducir una película
sh('logcat -d > /sdcard/l.txt')
for i in range(9): k(U,w=.4)
k(L,L,L,L);k(O);shot('buscar',4);sh('input text night');shot('buscar-r',6);k('ENTER');k(B,w=1);shot('buscar-r2',4);k(D,D);shot('buscar-foco');k(O);shot('ficha',7);k(O);shot('play',14);shot('play2',4);k(O);shot('luces-ok',3)
k(U);shot('controles',2);k(R,R,R);shot('controles2',1);k(R);shot('controles3',1)
k(O);shot('accion',4);k(B);k(U);k(R);k(O);shot('accion2',4)
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|Casa|Catalogo| E ',l))[-60000:])
