import subprocess,threading,http.server,os,time
H="""<!doctype html><meta name=referrer content=strict-origin-when-cross-origin><body><div id=v></div><script>var o=[];function onYouTubeIframeAPIReady(){new YT.Player('v',{videoId:'M7lc1UVf-VE',playerVars:{autoplay:1,mute:1},events:{onReady:e=>{o.push('ready');document.title=o.join()},onStateChange:e=>{o.push('st'+e.data);document.title=o.join()},onError:e=>{o.push('err'+e.data);document.title=o.join()}}})}</script><script src=https://www.youtube.com/iframe_api></script>"""
os.makedirs('/tmp/yt',exist_ok=True);open('/tmp/yt/index.html','w').write(H)
h=http.server.ThreadingHTTPServer(('127.0.0.1',8099),lambda *a:http.server.SimpleHTTPRequestHandler(*a,directory='/tmp/yt'));threading.Thread(target=h.serve_forever,daemon=True).start()
r=subprocess.run(['google-chrome','--headless=new','--no-sandbox','--autoplay-policy=no-user-gesture-required','--virtual-time-budget=15000','--dump-dom','http://localhost:8099/'],capture_output=True,timeout=90).stdout.decode()
import re;print('LOG CONTROL',re.findall('<title>(.*?)</title>',r),flush=True)
