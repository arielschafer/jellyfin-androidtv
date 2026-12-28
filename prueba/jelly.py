import json,time,urllib.request as u,os
B='http://127.0.0.1:8096';A='MediaBrowser Client="p", Device="p", DeviceId="p", Version="1"'
def r(m,c,d=None,t=None):
    q=u.Request(B+c,method=m,data=json.dumps(d).encode() if d is not None else (b'' if m=='POST' else None),headers={'Content-Type':'application/json','Authorization':A+(f', Token="{t}"' if t else '')})
    x=u.urlopen(q,timeout=30).read();return json.loads(x) if x else None
for i in range(60):
    try: r('GET','/System/Info/Public');r('GET','/Startup/User');break
    except Exception as e: time.sleep(3)
w='x'+os.urandom(6).hex()
def p(*a):
    try: v=r(*a);print('LOG',a[1],'ok');return v
    except Exception as e: print('LOG',a[1],e)
p('POST','/Startup/Configuration',{'UICulture':'es','MetadataCountryCode':'MX','PreferredMetadataLanguage':'es'})
p('POST','/Startup/User',{'Name':'raiz','Password':w});p('POST','/Startup/RemoteAccess',{'EnableRemoteAccess':True,'EnableAutomaticPortMapping':False});p('POST','/Startup/Complete')
t=p('POST','/Users/AuthenticateByName',{'Username':'raiz','Pw':w})['AccessToken']
p('POST','/Library/VirtualFolders?name=Pelis&collectionType=movies&paths=%2Fmedia%2Fpelis&refreshLibrary=true',{'LibraryOptions':{}},t)
time.sleep(20)
p('POST','/Library/VirtualFolders?name=Series&collectionType=tvshows&paths=%2Fmedia%2Fseries&refreshLibrary=true',{'LibraryOptions':{}},t)
open('/tmp/jt','w').write(t)
for n in ['demo','ana','seba']:
    x=p('POST','/Users/New',{'Name':n},t);z=x['Policy'];z['IsHidden']=False;p('POST',f"/Users/{x['Id']}/Policy",z,t)
print('LOG publicos',[(x['Name'],x.get('HasPassword')) for x in r('GET','/Users/Public')])

for i in range(40):
    x=r('GET','/Items?recursive=true&includeItemTypes=Movie&fields=ProviderIds',None,t)['Items']
    if len(x)>=4 and all(y.get('ProviderIds',{}).get('Tmdb') for y in x): break
    time.sleep(3)
    if i in (8,18,28) and len(x)<4: p('POST','/Library/Refresh',None,t)
print('LOG biblioteca',i,[(y['Name'],y.get('ProviderIds')) for y in x])

for i in range(50):
    z=r('GET','/Items?recursive=true&includeItemTypes=Series,Episode&fields=ProviderIds',None,t)['Items']
    if len([y for y in z if y['Type']=='Episode'])>=3 and any(y['Type']=='Series' and y.get('ProviderIds',{}).get('Tmdb') for y in z): break
    if i%10==5: p('POST','/Library/Refresh',None,t)
    time.sleep(4)
print('LOG series',i,[(y['Name'],y['Type'],y.get('ProviderIds',{}).get('Tmdb')) for y in z],flush=True)
time.sleep(5)
