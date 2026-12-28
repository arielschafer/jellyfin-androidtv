import subprocess as S,time,re,os,json,urllib.request as u
os.makedirs('salida',exist_ok=True);N=[0]
PK='org.jellyfin.androidtv.movil'
def a(*c,t=60):
    try: return S.run(['adb',*c],capture_output=True,timeout=t).stdout
    except S.TimeoutExpired: return b''
def sh(c): return a('shell',c).decode(errors='replace')
def shot(n,w=2):
    time.sleep(w);N[0]+=1;open(f'salida/{N[0]:02d}-{n}.png','wb').write(a('exec-out','screencap','-p'));print('foto',n,flush=True)
def dump(): sh('uiautomator dump /sdcard/d.xml');return sh('cat /sdcard/d.xml')
def textos(): return re.findall(r'(?:text|content-desc)="([^"]+)"',dump())
def tap(pat,n=0,tries=5,w=1.5):
    for _ in range(tries):
        m=[x for x in re.findall(r'<node [^>]*>',dump()) if re.search(r'(?:text|content-desc)="'+pat,x)]
        if m and len(m)>n:
            x1,y1,x2,y2=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',m[n]).groups());sh(f'input tap {(x1+x2)//2} {(y1+y2)//2}');time.sleep(w);return True
        time.sleep(2)
    print('LOG no está',pat,textos()[:12],flush=True);return False
def baja(n=1,d=1100):
    for _ in range(n): sh(f'input swipe 540 1700 540 {1700-d} 350');time.sleep(1.2)
def sube(n=1):
    for _ in range(n): sh('input swipe 540 700 540 1900 300');time.sleep(.8)
apk=[f'{d}/{f}' for d,_,fs in os.walk('app/build/outputs/apk/release') for f in fs if f.endswith('.apk')][0]
print('LOG apk',os.path.getsize(apk)>>20,'MB',a('install','-r','-g',apk,t=300))
sh('settings put secure immersive_mode_confirmations confirmed');a('root');time.sleep(4);D_=f'/data/data/{PK}'
sh(f'mkdir -p {D_}/no_backup');open('/tmp/casa.json','w').write('{"url":"http://10.0.2.2:8123","refresh_token":"r"}');a('push','/tmp/casa.json',f'{D_}/no_backup/casa.json')
sh(f'chown -R $(stat -c %U:%G {D_}) {D_}/no_backup; restorecon -R {D_}');sh(f'cmd locale set-app-locales {PK} --locales es-AR')
def abrir(): sh(f'am start -n {PK}/org.jellyfin.androidtv.movil.MovilActivity')
def api(c):
    t=open('/tmp/jt').read();return json.loads(u.urlopen(u.Request('http://127.0.0.1:8096'+c,headers={'Authorization':f'MediaBrowser Token="{t}"'}),timeout=20).read())
def estado(n):
    try:
        us=[x for x in api('/Users') if x['Name']=='demo'][0]['Id']
        print('LOG servidor',n,[(x['Name'],x['UserData']['PlaybackPositionTicks']//10**7,x['UserData']['Played']) for x in api(f'/Items?userId={us}&recursive=true&includeItemTypes=Episode,Movie&sortBy=SortName')['Items']],flush=True)
    except Exception as e: print('LOG servidor',e)
def toque(): sh('input tap 1200 330');time.sleep(.6)
abrir();time.sleep(9)
tap('Ejemplo');sh('input text 10.0.2.2:8096');sh('input keyevent 66');time.sleep(9)
tap('demo');time.sleep(16);tap('Omitir',tries=3);time.sleep(4)
def huellas(n):
    try:
        us=[x for x in api('/Users') if x['Name']=='demo'][0]['Id'];d=api(f'/DisplayPreferences/casa-gustos?userId={us}&client=casa')['CustomPrefs']
        print('LOG huellas',n,[(h['clave'],h['nombre'],'vista' if h.get('vista') else '',h.get('gusto',0)) for h in json.loads(d.get('huellas') or '[]')],flush=True)
    except Exception as e: print('LOG huellas',e,flush=True)
def recorre(n):
    c={}
    for i in range(9):
        for x in set(textos()): c[x]=c.get(x,0)+1
        baja()
    print('LOG recorrido',n,{k:v for k,v in c.items() if re.search('Simpson|Thrones|Interstellar|Grey|Dune|Origen|Porque|Top|Seguir|Agregados|Recomend',k)},flush=True);sube(12)
def ir(t): sh('input keyevent 4');time.sleep(1);tap(t,n=-1,w=3)
def busca(q):
    tap('Buscar',n=-1,w=2);tap('Series y pel|simpsons|game|interstellar|grey');sh('input keyevent KEYCODE_MOVE_END');sh('input keyevent '+' '.join(['67']*14));sh('input text '+q);time.sleep(7);sh('input keyevent 111');time.sleep(1)
shot('inicio',14);recorre('antes');estado('antes')
busca('simpsons');shot('busca1',1);tap('Los Simpson|The Simpsons',n=-1);time.sleep(8);shot('ficha',1);tap('Marcar vista');shot('marcada',.4);time.sleep(4);print('LOG ficha',textos()[:14]);estado('serie');huellas('serie')
sh('input keyevent 4');time.sleep(2);tap('Inicio',n=-1,w=5);shot('inicio2',2);recorre('sin simpson')
busca('simpsons');shot('busca2',1);print('LOG busca2',textos()[:12])
busca('interstellar');tap('Interstellar',n=-1);time.sleep(8);tap('Marcar vista');time.sleep(4);shot('peli',.5);sh('input keyevent 4');time.sleep(2)
busca('grey');tap('Grey',n=-1);time.sleep(8);tap('No me gusta');time.sleep(4);shot('nogusta',.5);sh('input keyevent 4');time.sleep(2)
tap('Inicio',n=-1,w=4)
print('LOG largo',end=' ')
m=[x for x in re.findall(r'<node [^>]*>',dump()) if 'content-desc="Dune"' in x]
if m:
    x1,y1,x2,y2=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',m[0]).groups());x,y=(x1+x2)//2,(y1+y2)//2;sh(f'input swipe {x} {y} {x} {y} 900');shot('menu',1.5);print(textos()[:14]);tap('Marcar como vista');time.sleep(5);shot('trasmenu',1)
else: print('sin Dune')
estado('pelis');huellas('todo')
sh(f'am force-stop {PK}');abrir();time.sleep(22);shot('reinicio',2);recorre('reinicio')
tap('Mi Jellyfin',n=-1,w=5);baja();shot('mio',2);print('LOG mio',textos()[:30])
busca('simpsons');tap('Los Simpson|The Simpsons',n=-1);time.sleep(8);print('LOG ficha3',textos()[:14]);tap('Vista');time.sleep(8);sh('input keyevent 4');time.sleep(2);tap('Inicio',n=-1,w=12);recorre('desmarcada');huellas('fin')
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|Movil|Descarg|ExoPlayer|Download| E ',l))[-90000:])
