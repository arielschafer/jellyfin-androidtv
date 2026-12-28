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
        if len(m)>n:
            x1,y1,x2,y2=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',m[n]).groups());sh(f'input tap {(x1+x2)//2} {(y1+y2)//2}');time.sleep(w);return True
        time.sleep(2)
    print('LOG no está',pat,textos()[:40],flush=True);return False
def baja(n=1,d=1100):
    for _ in range(n): sh(f'input swipe 540 1700 540 {1700-d} 350');time.sleep(1.2)
def sube(n=1):
    for _ in range(n): sh('input swipe 540 700 540 1900 300');time.sleep(.8)
apk=[f'{d}/{f}' for d,_,fs in os.walk('app/build/outputs/apk/release') for f in fs if f.endswith('.apk')][0]
print('LOG apk',os.path.getsize(apk)>>20,'MB',a('install','-r','-g',apk,t=300))
a('root');time.sleep(4);D_=f'/data/data/{PK}'
sh(f'mkdir -p {D_}/no_backup');open('/tmp/casa.json','w').write('{"url":"http://10.0.2.2:8123","refresh_token":"r"}');a('push','/tmp/casa.json',f'{D_}/no_backup/casa.json')
sh(f'chown -R $(stat -c %U:%G {D_}) {D_}/no_backup; restorecon -R {D_}');sh(f'cmd locale set-app-locales {PK} --locales es-AR')
def abrir(): sh(f'am start -n {PK}/org.jellyfin.androidtv.movil.MovilActivity')
abrir();shot('servidor',9)
tap('Ejemplo');sh('input text 10.0.2.2:8096');sh('input keyevent 66');shot('perfiles',9)
tap('demo');shot('gustos',14)
tap('Omitir');shot('inicio',9)
baja();shot('inicio2');baja(2);shot('inicio3');sube(5)
tap('Series');shot('series',5);tap('Todo')
tap('Buscar');tap('Series y pel');sh('input text dune');shot('buscar',6);sh('input keyevent 4')
tap('Mi Jellyfin');shot('mio',5);tap('Descargas del servidor');shot('enservidor',5);sh('input keyevent 4');time.sleep(1)
tap('Ajustes');shot('ajustes',2);sh('input keyevent 4');time.sleep(1)
baja();print('LOG mio',textos()[:40])
tap('Mis series',tries=2);shot('grilla',5)
tap('Los Simpson|The Simpsons');shot('ficha',9);baja();shot('episodios',3);baja(2);shot('ficha3');sube(4)
tap('Descargar T1|Descargar ');shot('calidad',4);tap('Estándar|Ahorro|Original');shot('bajando',6)
sh('input keyevent 4');tap('Descargas');shot('descargas',4)
for i in range(40):
    t=textos()
    if any('Estándar' in x and 'min' in x for x in t) or any('No se pudo' in x for x in t): break
    time.sleep(5)
print('LOG descarga',i,t);shot('descargado',1)
# en linea
tap('Inicio');time.sleep(2);tap('Buscar');tap('Borrar',tries=1);tap('Series y pel',tries=1);sh('input text inception');time.sleep(5);sh('input keyevent 4');tap('Inception|El origen|Origen',n=0);shot('peli',8)
tap('Reproducir');shot('video',12)
sh('input tap 1200 500');shot('controles',1)
tap('Audio y sub');shot('pistas',2);sh('input keyevent 4');time.sleep(1);sh('input tap 1200 500');time.sleep(1)
tap('Calidad');shot('calidades',2);tap('Media');shot('transcodificado',14)
print('LOG texto',textos());sh('input keyevent 4');time.sleep(3)
# sin conexion
sh('cmd connectivity airplane-mode enable');sh(f'am force-stop {PK}');time.sleep(3);abrir();shot('sinconexion',9)
print('LOG sin',textos())
tap('T1:E1|T1');shot('local',8);sh('input tap 1200 500');shot('local2',1);tap('Adelantar',w=.3);tap('Adelantar',w=.3);shot('local3',6);print('LOG local',textos());time.sleep(8);sh('input keyevent 4');shot('trasver',3)
sh('cmd connectivity airplane-mode disable');time.sleep(14);shot('volvio',3)
try:
    t=open('/tmp/jt').read();q=u.Request('http://127.0.0.1:8096/Users',headers={'Authorization':f'MediaBrowser Token="{t}"'});us=[x for x in json.loads(u.urlopen(q).read()) if x['Name']=='demo'][0]['Id']
    q=u.Request(f'http://127.0.0.1:8096/Users/{us}/Items/Resume',headers={'Authorization':f'MediaBrowser Token="{t}"'});print('LOG servidor',[(x['Name'],x['UserData']['PlaybackPositionTicks']//10**7) for x in json.loads(u.urlopen(q).read())['Items']])
except Exception as e: print('LOG servidor',e)
tap('Mi Jellyfin');tap('demo');shot('cambiar',5)
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|Movil|Descarg|ExoPlayer|Download| E ',l))[-90000:])
