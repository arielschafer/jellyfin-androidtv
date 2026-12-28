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
tap('demo');shot('gustos',16);tap('Omitir');shot('inicio',9);tap('Sorpr');shot('sorpresa',5);sh('input keyevent 4');time.sleep(1)
tap('Mi Jellyfin');time.sleep(4);baja();tap('Los Simpson|The Simpsons',n=1);time.sleep(8)
tap('Reproducir T1');shot('video',12);toque();shot('controles',.6)
tap('Audio y sub');shot('pistas',2);tap('Desactivados');toque();tap('Calidad');shot('calidades',2);tap('Media');shot('transcodificado',14);toque();shot('trans2',.5);print('LOG trans',textos())
sh('input swipe 1900 800 1900 400 400');shot('volumen',.2)
toque();tap('Volver');time.sleep(3);estado('tras ver');shot('reanudar',4)
sh('input swipe 540 700 540 1500 300')
tap('Descargar T1');tap('Estándar',w=4);sh('input keyevent 4');tap('Descargas')
for i in range(50):
    t=textos()
    if any('Estándar' in x and 'min' in x for x in t) or any('No se pudo' in x for x in t): break
    time.sleep(5)
print('LOG descarga',i,t)
sh('cmd connectivity airplane-mode enable');sh(f'am force-stop {PK}');time.sleep(3);abrir();shot('sinconexion',8)
tap('T1:E1|T1');shot('local',7);toque();shot('local2',.6)
sh('input tap 2020 860');shot('casifin',5);print('LOG casi',textos())
time.sleep(35);shot('terminado',1);print('LOG terminado',textos())
sh('cmd connectivity airplane-mode disable');time.sleep(20);abrir();shot('volvio',3);tap('Descargas');shot('renovado',6);print('LOG renovado',textos());estado('tras sincronizar')
for i in range(12):
    t=textos()
    if any('E2' in x for x in t): break
    time.sleep(5)
shot('renovado2',10);print('LOG renovado2',textos())
tap('Mi Jellyfin');tap('demo');shot('cambiar',5);tap('Ver juntos');tap('ana');shot('juntos',2);tap('Continuar');shot('conana',5);print('LOG ana',textos()[:12])
tap('demo');time.sleep(3);tap('seba');shot('seba',14);print('LOG seba',textos()[:14])
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|Movil|Descarg|ExoPlayer|Download| E ',l))[-90000:])
