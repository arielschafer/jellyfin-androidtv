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
sh(f'rm {D_}/no_backup/casa.json')
abrir();time.sleep(9)
tap('Ejemplo');sh('input text 10.0.2.2:8096');sh('input keyevent 66');time.sleep(9)
tap('demo');shot('sincasa',12);tap('Iniciar sesi');shot('casa',2)
tap('http|Direcci');sh('input keyevent KEYCODE_MOVE_END');sh('input keyevent --longpress '+' '.join(['67']*45));sh('input text http://10.0.2.2:8123');tap('Usuario');sh('input text tele');sh('input keyevent 61');sh('input text x');shot('casa2',1);sh('input keyevent 4');time.sleep(1);tap('Conectar',n=-1);time.sleep(14)
shot('gustos',2);print('LOG gustos',textos()[:12]);tap('Dune|Interstellar',tries=2);shot('gustos2',1);tap('Continuar|Omitir');shot('inicio',14)
baja(4);tap('Disney',tries=2) or (baja(),tap('Disney'));shot('plataforma',9);print('LOG plat',textos()[:10])
tap('Buscar');tap('Series y pel');sh('input text game');time.sleep(6);tap('Game of Thrones');sh('input keyevent 111');shot('ficha',8);print('LOG ficha',textos()[:14]);baja();shot('ficha2',2);sube()
tap('Agregar');shot('agregar',2);sh('input tap 540 300');time.sleep(1.5);baja();tap('Temporada',tries=3);shot('temporadas',2);sh('input tap 540 200');time.sleep(1)
tap('Mi Jellyfin');time.sleep(4);baja();tap('Los Simpson|The Simpsons',n=1);time.sleep(8)
tap('Reproducir T1',w=9);sh('input tap 1200 330; sleep 0.5; input tap 370 965');shot('pistas',2);x=textos();print('LOG pistas',x)
sh('input tap 400 300');time.sleep(5);sh('input tap 1200 330');shot('controles',.3)
sh('input tap 2050 78');shot('ampliado',.6);time.sleep(5)
sh('input tap 1200 330; sleep 0.5; input tap 1830 78');shot('bloqueado',.5);time.sleep(5);sh('input tap 1200 330');time.sleep(.5);tap('Desbloq',tries=1)
sh('input keyevent 3');shot('ventana',4);print('LOG vent',sh('dumpsys activity activities | grep -i -m3 pinned'))
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|Movil|Descarg|ExoPlayer|Download| E ',l))[-90000:])
