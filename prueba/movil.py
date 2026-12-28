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
import uuid;ep=[str(uuid.UUID(x['Id'])) for x in api('/Items?recursive=true&includeItemTypes=Episode&sortBy=SortName')['Items']];print('LOG ids',ep)
R_=f'am start -n {PK}/org.jellyfin.androidtv.movil.ReproductorActivity --es video '
print(sh(R_+ep[0]));time.sleep(9)
toque();sh('input tap 420 930');shot('pistas',1.5);print('LOG pistas',textos())
tap('Desactivados');time.sleep(3);shot('sinsub',.5)
toque();sh('input tap 420 930');time.sleep(1.5);tap('Español|Latino');shot('consub',4)
toque();sh('input tap 1830 80');shot('bloqueado',.5);time.sleep(5);toque();shot('bloqueado2',.3);tap('Desbloq',tries=1,w=.2);time.sleep(5)
toque();sh('input tap 1960 880');shot('casi',5);print('LOG casi',textos());tap('Siguiente',tries=2);shot('siguiente',9);print('LOG sig',textos())
toque();sh('input tap 2040 80');shot('ampliado',.5)
sh('input keyevent 3');shot('ventana',5);print('LOG vent',sh('dumpsys activity activities | grep -iE "pinned|mWindowingMode=pinned|ReproductorActivity" | head -5'))
open('salida/log.txt','w').write('\n'.join(l for l in a('logcat','-d').decode(errors='replace').splitlines() if re.search(r'FATAL|AndroidRuntime|jellyfin|Movil|Descarg|ExoPlayer|Download| E ',l))[-90000:])
