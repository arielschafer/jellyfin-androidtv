import json,re,sys,datetime
from http.server import *
from urllib.parse import *
T=[l.split('|') for l in """1399|Game of Thrones|zZqpAXxVSBtxV9qPBcscfXBcL2w|2011~456|The Simpsons|8HHJUncPJ30rmYAuSRYjHpz2B3R|1989~37606|The Amazing World of Gumball|gmO3aezFgDcrhcymhNSJLGZ3CT|2011~1416|Grey's Anatomy|A4NwkQXTXElE5iAsne5RpvS8R2Z|2005~4614|NCIS|rHKRZCBpDFSNc45kzyf665LJYp3|2003~1434|Family Guy|jbTqU6BJMufoMnPSlO4ThrcXs3Y|1999~5920|The Mentalist|rJFqKcmMSttdNP58l0dVzY2NcTA|2008~107113|Only Murders in the Building|5GLTnUnyGVA2jGFFG9VcWRQGlM8|2021~1622|Supernatural|lirPqYLTtd6XZqGn4cS1wiesTq0|2005""".split('~')]
M=[l.split('|') for l in """969681|Spider-Man: Brand New Day|subj7knTn4DeS6KS7qI66EQKe9i|2027~771|Home Alone|ih2xVgeMS8R5WUetYE8Mr9hVTlB|1990~693134|Dune: Part Two|24Ov8wnusgnzXwjV1eDm0Lzo5da|2024~438631|Dune|fAccm71iLrz8MTZ5ite2hgWV7I4|2021~299536|Avengers: Infinity War|mDfJG3LC3Dqb67AZ52x3Z0jU0uB|2018~157336|Interstellar|8sNiAPPYU14PUepFNeSNGUTiHW|2014~27205|Inception|8ZTVqvKDQ8emSGUEMjsS4yHAwrp|2010""".split('~')]
P={'1399': '/6eEYfJtcJQ6e6J2lzkgzUDShR6V.jpg', '456': '/mpizUstxJmMbgMwc8MDEXQ6kXTP.jpg', '37606': '/al3wD1MqEfwifOBBFnBM5uOl9OT.jpg', '1434': '/oalgdH3vglKvg1SB4OaMyoJ29sx.jpg', '107113': '/AaQuoyvGkAH9RpL3QWxLRswpoVl.jpg', '969681': '/fBFjaDWfNslvrs6bJjknmG27wOS.jpg', '771': '/aVvL0pdGjX5RRfEvKTmw4Qy9aHm.jpg', '693134': '/d5rQu142ojSvZ2T14xrFZyhxjP8.jpg', '438631': '/vWoLrjl0Ls7e1JMtb7EO70pV9Dc.jpg', '299536': '/G7GOAKUjxIjMUVKBhXOviohEB0.jpg', '157336': '/oBvINgU5r10WHvG6VSopCOlWtJP.jpg', '27205': '/xgPGDEKkBrXhPaNmwIlf8e2RCMk.jpg'}
luces={'luz':True,'veladores':False,'aire':True,'ventilador':False};aire=24
PED=set();GONE=set()
_d=lambda h,e,n,t,ep,c,tot,f,ti,st:dict(id=ep,hash=h,total=tot,falta=f,tiempo=ti,estado=st,paso='downloading',aviso='',origen='serie',nombre=n,tmdb=1,temporada=t,episodio=ep,capitulo=c,afiche='https://image.tmdb.org/t/p/w342'+P[e],fondo='')
DL=[_d('AAAAAAAA1','1434','9-1-1: Nashville',2,6,'Tears of the Nile',1679391332,1377401444,'03:38:09','downloading'),_d('AAAAAAAA2','456','Los Simpson',36,4,'Un capítulo',900000000,300000000,'00:07:10','paused')]+[_d('AAAAAAAA3','1399','Game of Thrones',3,i,'Cap',2e9,1.2e9,'1.02:00:00','downloading') for i in range(1,11)]+[dict(id=99,hash='AAAAAAAA4',total=4e9,falta=0,tiempo='',estado='completed',paso='importPending',aviso='',origen='pelicula',nombre='Dune',tmdb=2,afiche='https://image.tmdb.org/t/p/w342'+P['438631'],fondo='')]
G={'456':[16,35],'37606':[16,35],'1434':[16,35],'438631':[878,12],'693134':[878,12],'157336':[878,18],'27205':[878,28],'299536':[28,12,878],'4614':[80,18],'5920':[80,9648],'107113':[35,9648],'771':[35,10751]}
def it(x,tv):
    d={'originCountry':['AR'] if int(x[0])%2 else ['ES'],'id':int(x[0]),'mediaType':'tv' if tv else 'movie','backdropPath':'/'+x[2]+'.jpg','posterPath':P.get(x[0]),'genreIds':G.get(x[0],[18]),'originalLanguage':'en','voteAverage':8.1,'overview':'Texto de prueba para ver cómo queda el resumen en la pantalla de la tele, con dos o tres renglones de largo como los reales.','name' if tv else 'title':x[1],'firstAirDate' if tv else 'releaseDate':x[3]+'-02-10'}
    if x[0]=='456': d['mediaInfo']={'status':3,'downloadStatus':[{'size':1000,'sizeLeft':360}]}
    if x[0]=='1416': d['mediaInfo']={'status':3,'downloadStatus':[]}
    return d
def script(n,b):
    global aire
    if n=='cine_panel':
        on=luces
        def c(i,nm,ic,e,aj): return dict(id=i,nombre=nm,icono=ic,activo=on[i],estado=e,ajuste=aj)
        return dict(nombre='Dormitorio',temperatura='26°',camara='camera.x',camara_nombre='Cámara de adelante',luces_prendidas=on['luz'] or on['veladores'],luces_texto='Luz principal',items=[c('luz','Luz principal','luz','Prendida' if on['luz'] else 'Apagada',False),c('veladores','Veladores','luz','20%' if on['veladores'] else 'Apagados',True),c('aire','Aire','aire',f'{aire}°' if on['aire'] else 'Apagado',True),c('ventilador','Ventilador','ventilador','50%' if on['ventilador'] else 'Apagado',True)])
    if n=='cine_accion':
        a=b['accion']
        if a=='apagar_luces': luces['luz']=luces['veladores']=False
        elif a=='aire_mas': aire+=1
        elif a in luces: luces[a]=not luces[a]
        return None
    if n=='cine_plataformas': return dict(region='AR',plataformas=[dict(nombre='Disney+',id=337,red=2739),dict(nombre='HBO Max',id=1899,red=49)],excluir=[8])
    if n=='cine_eliminar': print('PEDIDO',n,b,flush=True); return {'ok':False,'mensaje':'Esta serie ya no está descargada'}
    if n in ('cine_borrar','cine_dormir'): print('PEDIDO',n,b,flush=True); return {'ok':True}
    if n=='cine_descargar': return {'ok':True}
    if n=='cine_subtitulo': return {'ok':False,'mensaje':'No encontré este video en Bazarr'}
    if n=='cine_descargas':
        P0='https://image.tmdb.org/t/p/w342'
        if b['paso']=='lista': #ENVIVO
            z=[dict(DL[0],hash='AAAAAAA%d'%i,tmdb=t,temporada=2,episodio=i,vivo=dict(DL[0]['vivo'],velocidad=v)) for t in (456,) for i,v in ((1,9e5),(2,3.4e5))]
            return {'ok':True,'lista':[x for x in DL if x['hash'] not in GONE]+z}
        if b['paso']=='subtitulo':
            import time as tt;print('DESC',b,flush=True);tt.sleep(5)
            return {'ok':True,'parecido':2,'detalle':'x','texto':''.join(f"{i+1}\r\n00:0{i*2//60}:{i*2%60:02d},000 --> 00:0{(i*2+1)//60}:{(i*2+1)%60:02d},900\r\n<i>De Subdivx, segundo {i*2}</i>\r\n\r\n" for i in range(110))}
        if b['paso']=='eliminar': GONE.add(b['hash'])
        print('DESC',b,flush=True);return {'ok':True}
    if n=='cine_capitulo':
        if b['paso']=='pedir': print('PEDIDO',b,flush=True)
        if b['paso']=='pedir': PED.add((b['temporada'],b['episodio']));return {'ok':True}
        return {'ok':True,'bajadas':[{'size':1000,'sizeLeft':580,'timeLeft':'00:07:10','episode':{'seasonNumber':3,'episodeNumber':1}}],'buscando':[{'temporada':t,'episodio':e} for t,e in PED]}
    if n=='cine_seerr':
        r=b['ruta'];q=parse_qs(urlparse(r).query)
        if 'trending' in r: return {'ok':True,'datos':{'results':[x for i in range(9) for x in ([it(T[i],True)]+([it(M[i],False)] if i<len(M) else []))]}}
        m=re.match(r'(tv|movie)/(\d+)/(recommendations|similar)',r)
        if m: return {'ok':True,'datos':{'results':[it(x,m[1]=='tv') for x in (T if m[1]=='tv' else M)]}}
        if q.get('watchProviders')==['8']:
            tv='/tv' in r;L=(T if tv else M);L=L[:2] if q.get('watchRegion')==['AR'] else L
            if q.get('page',['1'])!=['1']: return {'ok':True,'datos':{'results':[]}}
            return {'ok':True,'datos':{'results':[dict(it(x,tv),popularity=90.5-n) for n,x in enumerate(L)]}}
        m=re.match(r'tv/(\d+)/season/(\d+)$',r)
        if m:
            n=int(m[2]);return {'ok':True,'datos':{'seasonNumber':n,'episodes':[{'episodeNumber':i,'name':f'Capítulo de prueba {i}','overview':'Resumen del capítulo, con un par de renglones para ver cómo entra el texto al lado de la foto y si se corta bien.','stillPath':'https://image.tmdb.org/t/p/original//'+T[(n+i)%9][2]+'.jpg','airDate':'2027-02-0%d'%i if n==4 or (n==3 and i>6) else f'{2020+n}-01-0{i}'} for i in range(1,9)]}}
        m=re.match(r'(tv|movie)/(\d+)$',r)
        if m:
            x=([y for y in T+M if y[0]==m[2]] or [[m[2],'Título']+T[0][2:]])[0];d=it(x,m[1]=='tv');d['origen']=[{'nombre':'HBO','logo':'/tuomPhY2UtuPTqqFnKMVHvSb724.png'},{'nombre':'Netflix','logo':'/wwemzKWzjKYJFfCeiB57q3r4Bcm.png'},{'nombre':'Canal sin logo','logo':''}][int(m[2])%3];d['plataformas']=[337] if int(m[2])%3 else [];d['redes']=[];d['elenco']=[{'nombre':'Persona %d'%i,'personaje':'Personaje %d'%i,'foto':''} for i in range(1,12)];d['genres']=[{'id':g,'name':{16:'Animación',35:'Comedia',878:'Ciencia ficción',80:'Crimen'}.get(g,'Drama')} for g in G.get(m[2],[18])];d['runtime']=128;d.update({'overview':''} if m[2]=='138' else {});d['videos']=[{'clave':'M7lc1UVf-VE','nombre':'Tráiler oficial','tipo':'Trailer'},{'clave':'U2Qp5pL3ovA','nombre':'Tráiler 2','tipo':'Trailer'}]
            d['seasons']=[{'seasonNumber':i,'episodeCount':8,'airDate':f'{2020+i}-01-10' if i<4 else '2027-03-10'} for i in range(5)]
            
            if m[1]=='tv': d['mediaInfo']={'status':3,'requests':[{'seasons':[{'seasonNumber':2}]}],'downloadStatus':[{'size':1000,'sizeLeft':1000-i*300,'timeLeft':'00:%02d:10'%(30-i*8),'episode':{'seasonNumber':2,'episodeNumber':i}} for i in (1,2,3)]}
            return {'ok':True,'datos':d}
        if 'network' in q: return {'ok':True,'datos':{'results':[dict(it(T[int(q['network'][0])%7],True),id=900+int(q['network'][0]),firstAirDate='2027-01-14')]}}
        tv='tv?' in r or 'search' in r
        L=[it(x,tv) for x in (T if tv else M)]
        k=len(r)%5;return {'ok':True,'datos':{'results':L[k:]+L[:k]}}
class H(BaseHTTPRequestHandler):
    def do_GET(s):
        s.send_response(200);d=open('prueba/cam.jpg','rb').read();s.send_header('Content-Length',str(len(d)));s.end_headers();s.wfile.write(d)
    def do_POST(s):
        b=s.rfile.read(int(s.headers.get('Content-Length',0))).decode();p=urlparse(s.path).path
        if p=='/auth/login_flow': o={'flow_id':'f','type':'form'}
        elif p.startswith('/auth/login_flow/'): o={'type':'create_entry','result':'c'}
        elif p=='/auth/token': o={'access_token':'a','refresh_token':'r','expires_in':1800}
        else:
            r=script(p.split('/')[-1],json.loads(b or '{}'));o={'changed_states':[],'service_response':r} if r is not None else []
        d=json.dumps(o).encode();s.send_response(200);s.send_header('Content-Type','application/json');s.send_header('Content-Length',str(len(d)));s.end_headers();s.wfile.write(d)
    def log_message(s,*a): print(s.path,flush=True)

import threading,time
VIVO='a'*40;V=open('prueba/v.mkv','rb').read();T0=[None]
def LISTO():
    if T0[0] is None: return int(len(V)*.25)
    return min(len(V),int(len(V)*(.25+(time.time()-T0[0])/400)))
class S(BaseHTTPRequestHandler):
    protocol_version='HTTP/1.1'
    def log_message(s,*a): pass
    def do_GET(s):
        if s.path=='/estado':
            d=json.dumps({'ok':True,'videos':{VIVO:{'total':len(V),'listo':LISTO()}}}).encode();s.send_response(200);s.send_header('Content-Length',str(len(d)));s.end_headers();s.wfile.write(d);return
        if T0[0] is None: T0[0]=time.time()
        r=re.match(r'bytes=(\d+)-',s.headers.get('Range','') or '');a=int(r[1]) if r else 0;print('VIVO rango',a,flush=True)
        s.send_response(206 if r else 200);s.send_header('Content-Length',str(len(V)-a));s.send_header('Accept-Ranges','bytes');s.send_header('Content-Type','video/x-matroska')
        if r: s.send_header('Content-Range',f'bytes {a}-{len(V)-1}/{len(V)}')
        s.end_headers()
        try:
            while a<len(V):
                h=len(V) if a>len(V)*.98 else LISTO()
                if h<=a: time.sleep(.5);continue
                b=min(h,a+65536);s.wfile.write(V[a:b]);a=b
        except OSError: pass
threading.Thread(target=ThreadingHTTPServer(('0.0.0.0',8099),S).serve_forever,daemon=True).start()
def vv(l,v,c=False): return dict(url='http://10.0.2.2:8099/v/'+VIVO,total=100e6,listo=l,velocidad=v,completo=c,final=True)
DL[0].update(duracion=43,total=1.6e9,falta=8e8,vivo=vv(5e8,9e5));DL[1].update(duracion=22)
DL.insert(1,dict(DL[0],hash='AAAAAAAA9',nombre='The Simpsons',falta=1.5e9,vivo=vv(1e7,3.5e5)))
ThreadingHTTPServer(('0.0.0.0',8123),H).serve_forever()
