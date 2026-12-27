#!/bin/bash
# Instala el programa que deja ver un video mientras se descarga. Se corre dentro del contenedor de qBittorrent.
# Para quitarlo: bash instalar-vivo.sh quitar
set -e
if [ "$1" = quitar ]; then
	systemctl disable --now cine-vivo 2>/dev/null || true
	rm -f /etc/systemd/system/cine-vivo.service /etc/cine-vivo.json /usr/local/bin/cine-vivo.py
	systemctl daemon-reload
	echo "Quitado."
	exit 0
fi
command -v systemctl >/dev/null || { echo "Este contenedor no usa systemd, no se puede instalar acá."; exit 1; }
if ! command -v python3 >/dev/null; then
	echo "Instalando Python…"
	apt-get update -qq && apt-get install -y -qq python3 >/dev/null
fi
if ! command -v bsdtar >/dev/null; then
	echo "Instalando lo necesario para abrir subtítulos comprimidos…"
	(apt-get update -qq && apt-get install -y -qq libarchive-tools >/dev/null) || echo "No se pudo; los que vengan en .rar no se van a poder abrir."
fi

cat > /usr/local/bin/cine-vivo.py <<'FIN_DEL_PROGRAMA'
#!/usr/bin/env python3
"""Entrega a la tele el video de un torrent mientras se descarga. Solo lee archivos, no modifica ninguno."""
import http.cookiejar
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from io import BytesIO
from collections import deque
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

CONF = json.load(open(sys.argv[1] if len(sys.argv) > 1 else '/etc/cine-vivo.json'))
QBIT = CONF.get('qbit', 'http://127.0.0.1:8080')
PUERTO = CONF.get('puerto', 8099)
CATEGORIAS = set(CONF.get('categorias', ['tv-sonarr', 'radarr']))
RECIENTE = 10  # Segundos que puede tardar en llegar al disco una parte terminada
VIDEO = ('.mkv', '.mp4', '.m4v', '.webm', '.ts')
BLOQUE = 256 * 1024
PACIENCIA = 600  # Segundos sin avanzar antes de cortar
CONTENIDO = {'.mkv': 'video/x-matroska', '.webm': 'video/webm', '.ts': 'video/mp2t'}


class Qbit:
    def __init__(self):
        self.cerrojo = threading.Lock()
        self.abridor = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.bloqueado = 0

    def _pedir(self, ruta, datos=None):
        cuerpo = urllib.parse.urlencode(datos).encode() if datos is not None else None
        with self.abridor.open(urllib.request.Request(QBIT + '/api/v2/' + ruta, cuerpo), timeout=15) as r:
            return r.read()

    def _entrar(self):
        # Tras varios intentos fallidos qBittorrent bloquea al que insiste
        if time.time() < self.bloqueado:
            raise OSError('usuario o clave de qBittorrent incorrectos')
        self.bloqueado = time.time() + 900
        r = self._pedir('auth/login', {'username': CONF['usuario'], 'password': CONF['clave']})
        if r.strip() == b'Fails.':
            raise OSError('usuario o clave de qBittorrent incorrectos')
        self.bloqueado = 0

    def pedir(self, ruta, datos=None):
        with self.cerrojo:
            try:
                return self._pedir(ruta, datos)
            except urllib.error.HTTPError as e:
                if e.code not in (401, 403):
                    raise
            self._entrar()
            return self._pedir(ruta, datos)

    def json(self, ruta):
        return json.loads(self.pedir(ruta))


class Video:
    """El video de un torrent, con las partes que ya están en el disco."""

    def __init__(self, hash_, clave, archivo, desde, pieza, ruta):
        self.hash = hash_
        self.clave = clave  # El hash, con el número de archivo cuando el torrent trae varios videos
        self.nombre = archivo['name']
        self.total = archivo['size']
        self.desde = desde
        self.pieza = pieza
        self.ruta = ruta
        self.piezas = []
        self.llegadas = {}
        self.completo = False
        m = re.search(r's(\d{1,2})[ ._-]*e(\d{1,3})|(?<!\d)(\d{1,2})x(\d{1,3})(?!\d)', os.path.basename(self.nombre), re.I)
        self.capitulo = (int(m[1] or m[3]), int(m[2] or m[4])) if m else None
        self.muestras = deque(maxlen=30)
        self.usado = 0
        self.visto = time.time()

    def actualizar(self, t, piezas):
        self.visto = time.time()
        self.completo = t['progress'] >= 1
        primera, ultima = self.desde // self.pieza, (self.desde + self.total - 1) // self.pieza
        if self.piezas and not self.completo:
            for n in range(primera, min(ultima + 1, len(piezas))):
                if piezas[n] == 2 and self.piezas[n] != 2:
                    self.llegadas[n] = time.time()
        self.piezas = piezas
        self.muestras.append((time.time(), t['completed']))

    @property
    def velocidad(self):
        if len(self.muestras) < 2:
            return 0
        (t0, b0), (t1, b1) = self.muestras[0], self.muestras[-1]
        return max(0, int((b1 - b0) / max(1, t1 - t0)))

    def listo(self, pos):
        """Hasta qué byte se puede leer sin interrupciones a partir de una posición."""
        if self.completo:
            return self.total
        n = (self.desde + pos) // self.pieza
        while n < len(self.piezas) and self.piezas[n] == 2:
            n += 1
        return max(pos, min(self.total, n * self.pieza - self.desde))

    def reciente(self, pos):
        """Si la parte terminó de bajar recién, puede no estar en el disco todavía."""
        n = (self.desde + pos) // self.pieza
        return any(time.time() - self.llegadas.get(i, 0) < RECIENTE for i in (n, n + 1))

    def antes(self):
        """Lo que falta bajar de los archivos anteriores, porque el torrent baja en orden."""
        return 0 if self.completo else sum(1 for p in self.piezas[:self.desde // self.pieza] if p != 2) * self.pieza

    def estado(self):
        # El reproductor necesita leer el índice, que está al final del archivo
        final = max(0, self.total - 1 - int(min(self.total * 0.005, 8e6)))
        return {'nombre': os.path.basename(self.nombre), 'total': self.total, 'listo': self.listo(0),
                'velocidad': self.velocidad, 'completo': self.completo,
                'final': self.listo(final) >= self.total, 'antes': self.antes(),
                'temporada': self.capitulo and self.capitulo[0], 'episodio': self.capitulo and self.capitulo[1], 'clave': self.clave}


qbit = Qbit()
videos = {}
descartados = {}
cambio = threading.Condition()
problema = 'arrancando'


def preparar(t):
    archivos = qbit.json('torrents/files?hash=' + t['hash'])
    if not archivos:
        return []
    archivos.sort(key=lambda a: a['index'])
    pieza = qbit.json('torrents/properties?hash=' + t['hash'])['piece_size']
    grandes = [a for a in archivos if a['name'].lower().endswith(VIDEO) and a['size'] > CONF.get('minimo', 50e6)
               and not re.search(r'(^|[/ ._-])sample([/ ._-]|$)', a['name'], re.I)]
    lista = []
    desde = 0
    for a in archivos if pieza > 0 else []:
        # La cuenta tiene que coincidir con lo que informa qBittorrent
        if desde // pieza != a['piece_range'][0] and a['size'] > 0:
            if a['piece_range'][0] * pieza < desde:
                break
            desde = a['piece_range'][0] * pieza  # Archivos alineados al inicio de una pieza
        if a in grandes:
            clave = t['hash'] if len(grandes) == 1 else f"{t['hash']}-{a['index']}"
            lista.append(Video(t['hash'], clave, a, desde, pieza, os.path.join(t['save_path'], a['name'])))
        desde += a['size']
    if len(lista) != len(grandes) or not lista or len(lista) > 1 and any(v.capitulo is None for v in lista):
        descartados[t['hash']] = time.time()
        return []
    return lista


def revisar():
    vistos = set()
    conocidos = {v.hash for v in list(videos.values())}
    for t in qbit.json('torrents/info'):
        h = t['hash']
        bajando = t['progress'] < 1
        if t['category'] not in CATEGORIAS or not (bajando or h in conocidos) or h in descartados:
            continue
        if h not in conocidos:
            nuevos = preparar(t)
            if not nuevos:
                continue
            videos.update({v.clave: v for v in nuevos})
        if bajando:
            if not t['seq_dl']:
                qbit.pedir('torrents/toggleSequentialDownload', {'hashes': h})
            if not t['f_l_piece_prio']:
                qbit.pedir('torrents/toggleFirstLastPiecePrio', {'hashes': h})
        piezas = qbit.json('torrents/pieceStates?hash=' + h) if bajando else []
        for v in list(videos.values()):
            if v.hash == h:
                vistos.add(v.clave)
                v.actualizar(t, piezas)
    ahora = time.time()
    for c, v in list(videos.items()):
        # Conservar un rato lo terminado, alguien puede estar viéndolo
        if c not in vistos and ahora - max(v.visto, v.usado) > 60 or v.completo and ahora - v.usado > 6 * 3600 and len(videos) > 60:
            del videos[c]


def estados():
    """Cada video, y los torrents con varios capítulos también con su hash para poder encontrarlos."""
    lista = sorted(videos.values(), key=lambda v: (v.hash, v.desde))
    salida = {v.clave: v.estado() for v in lista}
    for v in lista:
        if v.clave != v.hash:
            salida.setdefault(v.hash, {**salida[v.clave], 'capitulos': []})['capitulos'].append(salida[v.clave])
    return salida


def vigilar():
    global problema
    while True:
        try:
            revisar()
            problema = None
        except Exception as e:  # El servicio tiene que seguir aunque qBittorrent se reinicie
            if problema != str(e):
                print('qBittorrent:', e, flush=True)
            problema = str(e)
        with cambio:
            cambio.notify_all()
        time.sleep(2 if any(time.time() - v.usado < 30 for v in videos.values()) else 6)


SUBX = CONF.get('subx', 'https://subx-api.duckdns.org')
FAMILIAS = (('web', r'web|amzn|dsnp|hmax|atvp|\bnf\b|hulu|pcok|pmtp'), ('hdtv', r'hdtv|pdtv'), ('disco', r'blu-?ray|b[dr]-?rip|bdremux'), ('dvd', r'dvd'))
GRANDE = 8_000_000
guardados = {}
buscando = threading.Lock()


def familia(texto):
    return {nombre for nombre, patron in FAMILIAS if re.search(patron, texto, re.I)}


def grupo(version):
    m = re.search(r'-\s*([A-Za-z0-9]{2,20})(?:\[[^\]]*\])?(?:\.\w{3})?$', version.strip())
    return m[1].lower() if m else None


def parecido(version, texto):
    """2: hecho para la misma versión, 1: del mismo origen, 0: no se sabe, -1: de otro origen."""
    g = grupo(version)
    if g and re.search(r'(?<![a-z0-9])' + re.escape(g) + r'(?![a-z0-9])', texto, re.I):
        return 2
    mia, suya = familia(version), familia(texto)
    if not mia or not suya:
        return 0
    return 1 if mia & suya else -1


def subx(clave, ruta, **datos):
    url = SUBX + '/api/subtitles/' + ruta + ('?' + urllib.parse.urlencode(datos) if datos else '')
    pedido = urllib.request.Request(url, headers={'Authorization': 'Bearer ' + clave, 'User-Agent': 'cine-vivo/1.0'})
    try:
        with urllib.request.urlopen(pedido, timeout=15) as resp:
            return resp.read(GRANDE)
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None
        if e.code in (401, 403):
            raise OSError('SubX no aceptó la clave')
        if e.code == 429:
            raise OSError('SubX pide esperar un poco')
        raise OSError(f'SubX respondió {e.code}')


def abrir_texto(datos):
    for codigo in ('utf-8-sig', 'utf-16') if datos[:2] in (b'\xff\xfe', b'\xfe\xff') else ('utf-8-sig',):
        try:
            return datos.decode(codigo)
        except UnicodeDecodeError:
            pass
    return datos.decode('cp1252', errors='replace')


def archivos_srt(datos):
    """Devuelve (nombre, contenido) de cada subtítulo, venga suelto o comprimido."""
    if datos[:2] == b'PK':
        with zipfile.ZipFile(BytesIO(datos)) as z:
            return [(i.filename, z.read(i)) for i in z.infolist() if i.filename.lower().endswith('.srt') and i.file_size < GRANDE][:60]
    if datos[:4] == b'Rar!' or datos[:2] == b'7z':
        if not shutil.which('bsdtar'):
            return []
        with tempfile.TemporaryDirectory() as carpeta:
            with open(carpeta + '/s', 'wb') as f:
                f.write(datos)
            subprocess.run(['bsdtar', '-xf', 's', '--no-same-owner', '--no-same-permissions', '*.[sS][rR][tT]'], cwd=carpeta, timeout=20, capture_output=True)
            salida = []
            for raiz, _, nombres in os.walk(carpeta):
                for n in nombres:
                    ruta = os.path.join(raiz, n)
                    if n.lower().endswith('.srt') and os.path.isfile(ruta) and not os.path.islink(ruta) and os.path.getsize(ruta) < GRANDE:
                        salida.append((n, open(ruta, 'rb').read()))
            return salida[:60]
    return [('', datos)] if b'-->' in datos else []


def es_capitulo(nombre, temporada, episodio):
    m = re.search(r's(\d{1,2})[ ._-]*e(\d{1,3})|(?<!\d)(\d{1,2})x(\d{1,3})(?!\d)', nombre, re.I)
    return None if not m else (int(m[1] or m[3]), int(m[2] or m[4])) == (temporada, episodio)


def buscar_subtitulo(clave, d):
    temporada, episodio = d.get('temporada'), d.get('episodio')
    capitulo = temporada is not None and episodio is not None
    version = str(d.get('version') or '')
    titulo = re.sub(r'\s+', ' ', re.sub(r"[._:]+", ' ', str(d.get('titulo') or ''))).strip()
    fijos = {'limit': 100, 'video_type': 'episode' if capitulo else 'movie'}
    if capitulo:
        fijos.update(season=temporada, episode=episodio)
    intentos = []
    if d.get('imdb'):
        intentos.append({'imdb_id': d['imdb']})
    if titulo:
        intentos.append({'title': titulo})
        if capitulo:
            intentos.append({'title': titulo, 'episode': None})  # Temporadas completas
        intentos.append({'query': f'{titulo} S{temporada:02d}E{episodio:02d}' if capitulo else titulo})
    items = []
    for i in intentos:
        datos = subx(clave, 'search', **{k: v for k, v in {**fijos, **i}.items() if v is not None})
        items = json.loads(datos).get('items') or [] if datos else []
        if capitulo:
            items = [x for x in items if x.get('season') in (None, temporada) and x.get('episode') in (None, episodio)
                     and es_capitulo(str(x.get('title')), temporada, episodio) is not False]
        elif d.get('anio'):
            items = [x for x in items if not x.get('year') or abs(int(x['year']) - int(d['anio'])) <= 1]
        if items:
            break
    if not items:
        return {'ok': False, 'mensaje': 'Todavía no hay subtítulo en Subdivx'}
    texto = lambda x: f"{x.get('title') or ''} {x.get('description') or ''}"
    items.sort(key=lambda x: (parecido(version, texto(x)), int(x.get('downloads') or 0)), reverse=True)
    for x in items[:4]:
        datos = subx(clave, urllib.parse.quote(str(x['id'])) + '/download')
        archivos = archivos_srt(datos or b'')
        if capitulo and len(archivos) > 1:
            archivos = [a for a in archivos if es_capitulo(a[0], temporada, episodio)]
        archivos = [a for a in archivos if '-->' in abrir_texto(a[1])]
        if archivos:
            nombre, contenido = max(archivos, key=lambda a: (parecido(version, a[0]), 'forz' not in a[0].lower() and 'forced' not in a[0].lower()))
            ficha, suyo = parecido(version, texto(x)), parecido(version, nombre)
            return {'ok': True, 'texto': abrir_texto(contenido), 'parecido': 2 if 2 in (ficha, suyo) else suyo or ficha,
                    'detalle': texto(x)[:200], 'candidatos': len(items)}
    return {'ok': False, 'mensaje': 'No pude abrir los subtítulos que encontré', 'candidatos': len(items)}


def subtitulo(clave, d):
    llave = json.dumps(d, sort_keys=True)
    with buscando:
        for k, (vence, _) in list(guardados.items()):
            if vence < time.time():
                del guardados[k]
        if llave not in guardados:
            try:
                r = buscar_subtitulo(clave, d)
                guardados[llave] = (time.time() + (7200 if r['ok'] else 300), r)
            except Exception as e:
                print('SubX:', e, flush=True)
                return {'ok': False, 'mensaje': str(e)[:120]}
        return guardados[llave][1]


class Atender(BaseHTTPRequestHandler):
    protocol_version = 'HTTP/1.1'
    timeout = 900

    def log_message(self, *_):
        pass

    def responder(self, codigo, datos):
        cuerpo = json.dumps(datos).encode()
        self.send_response(codigo)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(cuerpo)))
        self.end_headers()
        if self.command != 'HEAD':
            self.wfile.write(cuerpo)

    def do_HEAD(self):
        self.do_GET()

    def do_POST(self):
        largo = int(self.headers.get('Content-Length') or 0)
        clave = self.headers.get('X-Clave', '').strip()
        if self.path != '/subtitulo' or not 0 < largo < 20_000 or not re.fullmatch(r'[\x21-\x7e]+', clave):
            self.close_connection = True
            return self.responder(400, {'ok': False, 'mensaje': 'Falta la clave de SubX' if not clave else 'Pedido inválido'})
        try:
            datos = json.loads(self.rfile.read(largo))
        except ValueError:
            return self.responder(400, {'ok': False, 'mensaje': 'Pedido inválido'})
        self.responder(200, subtitulo(clave, datos if isinstance(datos, dict) else {}))

    def do_GET(self):
        ruta = self.path.split('?')[0]
        if ruta == '/estado':
            return self.responder(200, {'ok': problema is None, 'mensaje': problema or '', 'videos': estados()})
        m = re.fullmatch(r'/v/([0-9A-Fa-f]{40,64}(?:-\d{1,5})?)', ruta)
        v = videos.get(m[1].lower()) if m else None
        if v is None:
            return self.responder(404, {'ok': False})
        self.enviar(v)

    def enviar(self, v):
        inicio, fin = 0, v.total - 1
        rango = re.fullmatch(r'bytes=(\d*)-(\d*)', self.headers.get('Range', '').strip())
        if rango and (rango[1] or rango[2]):
            if rango[1]:
                inicio = int(rango[1])
                fin = min(fin, int(rango[2])) if rango[2] else fin
            else:
                inicio = max(0, v.total - int(rango[2]))
        if inicio > fin:
            self.send_response(416)
            self.send_header('Content-Range', f'bytes */{v.total}')
            self.send_header('Content-Length', '0')
            return self.end_headers()
        self.send_response(206 if rango else 200)
        self.send_header('Content-Type', CONTENIDO.get(os.path.splitext(v.nombre)[1].lower(), 'video/mp4'))
        self.send_header('Accept-Ranges', 'bytes')
        self.send_header('Content-Length', str(fin - inicio + 1))
        if rango:
            self.send_header('Content-Range', f'bytes {inicio}-{fin}/{v.total}')
        self.end_headers()
        if self.command == 'HEAD':
            return
        self.connection.settimeout(900)
        archivo = None
        try:
            pos = inicio
            while pos <= fin:
                hasta = self.esperar(v, pos)
                if archivo is None:
                    archivo = self.abrir(v)
                if hasta is None or archivo is None:
                    self.close_connection = True
                    return
                archivo.seek(pos)
                datos = archivo.read(min(BLOQUE, hasta - pos, fin + 1 - pos))
                # Una parte recién terminada puede tardar un momento en llegar al disco
                intentos = 0
                while not v.completo and intentos < 30 and (not datos or self.vacio(datos) and v.reciente(pos)):
                    time.sleep(1)
                    intentos += 1
                    archivo.seek(pos)
                    datos = archivo.read(min(BLOQUE, hasta - pos, fin + 1 - pos))
                if not datos:
                    self.close_connection = True
                    return
                self.wfile.write(datos)
                pos += len(datos)
                v.usado = time.time()
        except (BrokenPipeError, ConnectionError, TimeoutError):
            self.close_connection = True
        finally:
            if archivo:
                archivo.close()

    @staticmethod
    def vacio(datos):
        return bytes(4096) in datos

    @staticmethod
    def abrir(v):
        for ruta in (v.ruta, v.ruta + '.!qB'):
            try:
                return open(ruta, 'rb')
            except FileNotFoundError:
                pass
        return None

    @staticmethod
    def esperar(v, pos):
        limite = time.time() + PACIENCIA
        while True:
            hasta = v.listo(pos)
            if hasta > pos:
                return hasta
            if time.time() > limite or v.clave not in videos:
                return None
            v.usado = time.time()
            with cambio:
                cambio.wait(5)


if __name__ == '__main__':
    threading.Thread(target=vigilar, daemon=True).start()
    ThreadingHTTPServer.daemon_threads = True
    ThreadingHTTPServer(('0.0.0.0', PUERTO), Atender).serve_forever()
FIN_DEL_PROGRAMA

if [ ! -s /etc/cine-vivo.json ]; then
	QBIT="${QBIT:-http://127.0.0.1:8080}"
	for intento in 1 2 3; do
		read -r -p "Usuario de qBittorrent: " CV_USUARIO
		read -r -s -p "Clave de qBittorrent (no se ve mientras escribís): " CV_CLAVE
		echo
		export QBIT CV_USUARIO CV_CLAVE
		if python3 - <<'FIN'
import json, os, sys, urllib.error, urllib.parse, urllib.request
e = os.environ
try:
    r = urllib.request.urlopen(e['QBIT'] + '/api/v2/auth/login', urllib.parse.urlencode({'username': e['CV_USUARIO'], 'password': e['CV_CLAVE']}).encode(), timeout=15)
    if r.read().strip() == b'Fails.':
        sys.exit('Usuario o clave incorrectos.')
except urllib.error.HTTPError as err:
    sys.exit('Usuario o clave incorrectos.' if err.code in (401, 403) else f'qBittorrent respondió {err.code}.')
except OSError as err:
    sys.exit(f'No se pudo hablar con qBittorrent: {err}')
os.umask(0o077)
json.dump({'qbit': e['QBIT'], 'usuario': e['CV_USUARIO'], 'clave': e['CV_CLAVE'], 'puerto': 8099}, open('/etc/cine-vivo.json', 'w'))
FIN
		then break; fi
		[ "$intento" = 3 ] && { echo "No se instaló. Revisá los datos y volvé a probar."; exit 1; }
	done
	unset CV_CLAVE CV_USUARIO
fi

cat > /etc/systemd/system/cine-vivo.service <<'FIN'
[Unit]
Description=Video de los torrents mientras se descargan, para la app de la tele
After=network.target

[Service]
ExecStart=/usr/bin/env python3 /usr/local/bin/cine-vivo.py
Restart=always
RestartSec=5
MemoryMax=256M

[Install]
WantedBy=multi-user.target
FIN
systemctl daemon-reload
systemctl enable -q cine-vivo
systemctl restart cine-vivo
sleep 9
if python3 -c "import json,urllib.request as u,sys; d=json.load(u.urlopen('http://127.0.0.1:8099/estado',timeout=10)); print(d['mensaje'] or 'Conectado con qBittorrent.'); sys.exit(not d['ok'])"; then
	echo "LISTO: quedó instalado y andando."
else
	echo "Quedó instalado, pero algo no anda. Pasale a Claude lo que dice arriba."
fi
