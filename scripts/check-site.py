"""Inspect the download page at phone, tablet and desktop sizes. No external HTTP requests."""
from pathlib import Path
from urllib.parse import urlparse,unquote
from playwright.sync_api import sync_playwright
import sys,os,json,hashlib,mimetypes,threading
from functools import partial
from http.server import SimpleHTTPRequestHandler,ThreadingHTTPServer
root=Path(__file__).resolve().parents[1]
os.chdir(root)
preview='--preview' in sys.argv
site=(root/('.work/site-preview' if preview else 'delivery/Darrio-site')).resolve()
out=root/'.work/webshots'
out.mkdir(exist_ok=True,parents=True)
def require(ok,reason):
    if not ok:raise RuntimeError(str(reason))
def response(route):
    target=urlparse(route.request.url)
    require(target.netloc=='darrio.example.test',target.netloc)
    filename=unquote(target.path.removeprefix('/v1/')) or 'index.html'
    file=(site/filename).resolve()
    require(site in file.parents and file.is_file(),filename)
    mime=mimetypes.guess_type(filename)[0] or 'application/octet-stream'
    if filename.endswith('.js'):mime='application/javascript'
    if filename.endswith('.svg'):mime='image/svg+xml'
    route.fulfill(path=str(file),content_type=mime)
errors=[]
reports=[]
with sync_playwright() as driver:
    browser=driver.chromium.launch(headless=True,args=['--disable-background-networking','--disable-sync','--no-first-run'])
    ctx=browser.new_context(viewport={'width':1440,'height':918},reduced_motion='reduce',device_scale_factor=1,locale='zh-CN',accept_downloads=True)
    ctx.route("https://**/*",response)
    ctx.route("http://**/*",response)
    page=ctx.new_page()
    page.on('pageerror',lambda err:errors.append(str(err)))
    page.on('console',lambda msg:errors.append(msg.text[:200]) if msg.type=='error' else None)
    page.goto((site/'index.html').as_uri())
    require(page.locator('#update-link').is_hidden(),'HTTPS required')
    for w,h in [(1440,918),(1280,800),(1024,768),(820,994),(781,900),(768,1024),(430,932),(390,844),(375,812),(360,800),(320,700)]:
        page.set_viewport_size({'width':w,'height':h})
        page.evaluate('window.scrollTo(0,0)')
        page.wait_for_function('Array.from(document.images).every(i=>i.complete && i.naturalWidth>0)')
        if w in [1440,1024,820,390,375,320]:
            page.screenshot(path=str(out/f'{w}-home.png'))
        for key in ('rules','nodes','photo','home'):
            page.locator(f'button[data-screen="{key}"]').click()
            page.wait_for_function('k=>document.getElementById("preview").src.endsWith(k+".png") && document.getElementById("preview").complete && document.getElementById("preview").naturalWidth>0',arg=key)
            require(page.locator(f'button[data-screen="{key}"]').get_attribute('aria-pressed')=='true',key)
        page.evaluate('document.querySelectorAll("details").forEach(d=>d.open=true)')
        result=page.evaluate('''() => ({
            width:innerWidth, content:document.documentElement.scrollWidth, height:document.documentElement.scrollHeight,
            problem:Array.from(document.querySelectorAll('h1,h2,h3,p,a,button,.pack,.copier,.rule-rows div,code'))
               .filter(el=>el.getBoundingClientRect().width && (el.getBoundingClientRect().right>innerWidth+1 || el.getBoundingClientRect().left<-1 || el.scrollWidth>el.clientWidth+1 && el.clientWidth>0)).map(e=>e.className+" "+e.textContent.trim().slice(0,24))
        })''')
        reports.append(result)
        print(result,flush=True)
        if w in [1440,375]:
            for name in ('guide','download','questions','privacy'):
                page.locator('#'+name).screenshot(path=str(out/f'{w}-{name}.png'))
        page.evaluate('document.querySelectorAll("details").forEach(d=>d.open=false)')
    page.locator('a.top-cta').click()
    require(page.url.endswith('#download'),'navigation')
    require(page.locator('.pack a[download]').count()==5,'packages')
    page.locator('details.rule-panel summary').click()
    require(page.locator('.rule-rows div').count()==8,'rules')
    page.locator('.answers details summary').first.click()
    require(page.locator('.answers details p').first.is_visible(),'accordion')
    page.goto('http://darrio.example.test/v1/')
    require(page.locator('#copy-update').count()==0,'HTTP must not offer app updates')
    ctx.grant_permissions(['clipboard-read','clipboard-write'],origin='https://darrio.example.test')
    page.goto('https://darrio.example.test/v1/')
    page.locator('#copy-update').click()
    require(page.evaluate('navigator.clipboard.readText()')=='https://darrio.example.test/v1/files/release.json','HTTPS manifest URL')
    page.locator('button[data-copy]').click()
    require(page.evaluate('navigator.clipboard.readText()')==page.locator('.copier code').inner_text(),'fingerprint copy')
    ctx.clear_permissions()
    page.add_init_script('Object.defineProperty(navigator,"clipboard",{value:undefined})')
    page.reload()
    page.locator('button[data-copy]').click()
    require(page.locator('#copy-manually').input_value()==page.locator('button[data-copy]').get_attribute('data-copy'),'manual copy')
    page.locator('#copy-update').click()
    require(page.locator('#copy-manually').input_value().endswith('files/release.json'),'manual URL')
    if not preview:
        page.goto((site/'index.html').as_uri())
        for url in page.locator('a[href],link[href],script[src],img[src]').evaluate_all('els=>els.map(e=>e.getAttribute("href")||e.getAttribute("src"))'):
            if url.startswith('#'):
                require(page.locator(url).count()==1,url);continue
            p=(site/url).resolve()
            require(site in p.parents and p.is_file() and p.stat().st_size>0,url)
        with page.expect_download(timeout=30000) as evt:
            page.locator('a.button.primary').click()
        download=evt.value
        original=site/'files'/download.suggested_filename
        require('arm64-v8a' in original.name and original.exists(),'ARM64 file')
        with open(download.path(),'rb') as a,open(original,'rb') as b:
            require(hashlib.file_digest(a,'sha256').digest()==hashlib.file_digest(b,'sha256').digest(),'download data')
        download.delete()
        def small_downloads(label):
            page.locator('.rule-panel > summary').click()
            for filename in ('Darrio-rules.png','routing-v2.json','release-public.pem','SHA256SUMS.txt','TESTING.md','verification.json','Darrio-Work.zip'):
                with page.expect_download(timeout=15000) as transfer:
                    page.locator(f'a[download][href="files/{filename}"]').first.click()
                received=transfer.value
                require(received.suggested_filename==filename and
                        Path(received.path()).read_bytes()==(site/'files'/filename).read_bytes(),filename)
                received.delete()
                print(label,filename,'已保存并核对',flush=True)
        small_downloads('本机')
        # 真实回环地址验证同源站点下载。只在本机短暂提供分发目录内的静态文件。
        class SiteFiles(SimpleHTTPRequestHandler):
            def log_message(self,*args):pass
        with ThreadingHTTPServer(('127.0.0.1',0),partial(SiteFiles,directory=str(site))) as server:
            endpoint='http://127.0.0.1:'+str(server.server_port)
            ctx.route(endpoint+'/**',lambda route:route.continue_())
            worker=threading.Thread(target=server.serve_forever,daemon=True)
            worker.start()
            try:
                page.goto(endpoint+'/index.html')
                require(page.locator('#copy-update').count()==0,'HTTP must not offer app updates')
                small_downloads('站点')
            finally:
                server.shutdown()
                worker.join(timeout=5)
    ctx.close()
    browser.close()
(out/'layout.json').write_text(json.dumps(dict(sizes=reports,errors=errors),ensure_ascii=False,indent=2),'utf8')
require(not errors,errors)
for r in reports: require(r['content']==r['width'] and not r['problem'],r)
print('OK',len(reports),'layouts')

