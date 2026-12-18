"""Mobile board integration test with deterministic SOAP fixtures and no live TAV calls."""
import http.server, json, sys, threading
from playwright.sync_api import sync_playwright

stalled=threading.Event()
release=threading.Event()
class Handler(http.server.SimpleHTTPRequestHandler):
    def log_message(self,*args): pass
    upgrade=False
    def do_GET(self):
        if self.path=='/stalled-tail.png':
            stalled.set()
            release.wait(18)
            self.send_response(204)
            self.end_headers()
            return
        if self.path=='/docs/sw.js':
            print('Serving', 'replacement' if Handler.upgrade else 'original', 'service worker',flush=True)
            # Point one test URL through the real logo fetch handler.
            worker=shell.replace("if(req.destination==='image'&&","if(req.url.endsWith('/stalled-tail.png')||req.destination==='image'&&")
            data=(worker.replace("prefix+'-shell-","prefix+'-shell-test-",1) if Handler.upgrade else worker).encode()
            self.send_response(200)
            self.send_header('Content-Type','application/javascript')
            self.send_header('Cache-Control','no-store')
            self.send_header('Content-Length',str(len(data)))
            self.end_headers()
            self.wfile.write(data)
            return
        super().do_GET()

from pathlib import Path
import json, struct, re
def capture(page, name):
    folder=Path('test-screens')
    folder.mkdir(exist_ok=True)
    page.screenshot(path=folder/(name+'.png'),animations='disabled')

root=Path('docs')
manifest=json.loads((root/'manifest.webmanifest').read_text())
assert manifest['name'] and manifest['short_name']
assert manifest['display']=='standalone'
assert manifest['start_url']==manifest['scope']==manifest['id']=='./'
assert manifest.get('prefer_related_applications') is False
shell=(root/'sw.js').read_text()
html=(root/'index.html').read_text()
assert 'rel="manifest" href="./manifest.webmanifest"' in html
assert 'rel="apple-touch-icon" href="./apple-touch-icon.png"' in html
assert {'192x192','512x512'} <= {i['sizes'] for i in manifest['icons'] if i.get('purpose','any')=='any'}
assert any(i.get('purpose')=='maskable' for i in manifest['icons'])
for i in manifest['icons']+[dict(src='./apple-touch-icon.png',sizes='180x180')]:
    png=(root/i['src']).read_bytes()
    assert png.startswith(b'\x89PNG\r\n\x1a\n')
    assert '%dx%d'%struct.unpack('>II',png[16:24])==i['sizes']
    assert i['src'] in shell
for p in root.iterdir():
    if p.suffix in ['.js','.html','.css','.webmanifest'] and p.name!='sw.js':
        assert './'+p.name in shell,p.name
print('Manifest, touch icon, install icons and offline assets verified.')

def fixture(arr,date):
    rows=[]

    for i,status in enumerate(['ON TIME','GATE CLOSED','BOARDING','COUNTER OPEN','FINAL CALL','CANCELLED']):
        rows.append(dict(afskey=date+str(i),flightLeg='ARRIVAL' if arr else 'DEPARTURE',
            airlineIata='G9',flightNumber=str(298+i),airlineName='Air Arabia',
            stad=date+' 21:20',etad=date+' 22:35',gate='102',
            path=dict(origin=dict(originIata='SHJ',originEn='SHARJAH'),destination=dict(destinationIata='SHJ',destinationEn='SHARJAH')),
            remark={'remarkEn':status}))
    payload='<Envelope><return>'+json.dumps(dict(flights=rows))+'</return></Envelope>'
    return dict(result=True,data=payload)

def respond(route):
    headers={'Access-Control-Allow-Origin':'*','Access-Control-Allow-Headers':'authorization,content-type','Access-Control-Allow-Methods':'POST'}
    if route.request.method=='OPTIONS':
        return route.fulfill(status=204,headers=headers)
    route.fulfill(json=fixture('>ARR<' in route.request.post_data,'16.12.2026'),headers=headers)

class Server(http.server.ThreadingHTTPServer):
    request_queue_size=64  # The entire app shell is requested concurrently.
server=Server(('127.0.0.1',0),Handler)
threading.Thread(target=server.serve_forever,daemon=True).start()
with sync_playwright() as pw:
    browser=getattr(pw,sys.argv[1]).launch()
    context=browser.new_context(viewport={'width':390,'height':844},is_mobile=True,has_touch=True)
    context.route('**/flights',respond)
    context.route('**/airlines-new/**',lambda route: route.abort())
    android=browser.new_context(user_agent='Android Chrome',viewport=dict(width=320,height=680))
    android.route('**/flights',respond)
    android.route('**/airlines-new/**',lambda r:r.abort())
    tag='v2.14.0-dev.10'
    name='TBS-Flights-v2.14.0.apk'
    apk=f'https://github.com/USLTD/TBS-Flights/releases/download/{tag}/{name}'
    android.route('https://api.github.com/**',lambda r:r.fulfill(
        headers={'Access-Control-Allow-Origin':'*'},
        json=[dict(tag_name=tag,prerelease=True,assets=[dict(name=name,browser_download_url=apk,size=76036),dict(name='latest.json')])]))
    mobile=android.new_page()
    mobile.clock.set_fixed_time('2026-12-16T15:00:00Z')
    mobile.goto('http://127.0.0.1:%d/docs/'%server.server_port)
    mobile.wait_for_selector('#apk[href$=".apk"]',timeout=8000)
    assert mobile.locator('#apk').get_attribute('href')==apk
    assert mobile.locator('#apk').inner_text().strip()=='Download APK'
    assert 'Preview 10' in mobile.locator('#apkVersion').inner_text()
    assert '75 KiB' in mobile.locator('#apkVersion').inner_text()
    assert 'background' in mobile.locator('#android').inner_text()
    assert 'web app' in mobile.locator('#install').inner_text()
    for width in (320,390,760):
        mobile.set_viewport_size(dict(width=width,height=760))
        assert mobile.evaluate('document.documentElement.scrollWidth<=innerWidth')
    mobile.set_viewport_size(dict(width=320,height=680))
    assert mobile.evaluate('document.documentElement.scrollWidth<=320')
    capture(mobile,'android-banner')
    mobile.click('#dismiss')
    assert mobile.is_hidden('#android')
    # A controlled WebKit reload may bypass browser routes. Force a GitHub
    # outage in the page so a live release cannot overwrite the test version.
    assert mobile.evaluate("JSON.parse(localStorage.getItem('tbs.apk')).tag_name")==tag
    mobile.add_init_script('''{
        const original=window.fetch;
        window.fetch=(url,opts)=>String(url).startsWith('https://api.github.com/') ?
            Promise.resolve(new Response('',{status:503})):original(url,opts);
    }''')
    mobile.reload(wait_until='domcontentloaded')
    mobile.click('#options')
    assert mobile.is_hidden('#android')
    assert mobile.locator('#nativeLink').get_attribute('href')==apk
    provide_data="""responses => {
        const original=window.fetch;
        window.fetch=(url,opts)=>{
            if(!String(url).endsWith('/flights'))return original(url,opts);
            const xml=JSON.parse(opts.body).soapData;
            const day=xml.includes('<minStad>17.12.2026')?1:0;
            const leg=xml.includes('>ARR<')?0:1;
            return Promise.resolve(new Response(JSON.stringify(responses[day][leg])));
        };
    }"""
    # Alternating completed flights exercise the actual clock, route and inline
    # gate/counter or carousel with all optional fields enabled on AMOLED.
    finished=[]
    for arr in (True,False):
        data=[]
        for i in range(12):
            minute=i*10+(5 if arr else 0)
            t='16.12.2026 %02d:%02d'%((10 if arr else 12)+minute//60,minute%60)
            data.append(dict(afskey='finished'+str(i),flightLeg='ARRIVAL' if arr else 'DEPARTURE',
                airlineIata='J2' if arr else 'LY',flightNumber=str((8223 if arr else 5108)+i),
                stad=t,etad=t,atad=t if arr or i else '16.12.2026 12:41',
                carousel='02' if arr else '',checkin='' if arr else '03',gate='' if arr else '102',
                path=dict(origin=dict(originIata='GYD'),destination=dict(destinationIata='TLV')),
                remark={'remarkEn':'LANDED' if arr else 'DEPARTED'}))
        finished.append(dict(result=True,data='<Envelope><return>'+json.dumps(dict(flights=data))+'</return></Envelope>'))
    mobile.add_init_script('('+provide_data+')('+json.dumps([finished,finished])+')')
    mobile.evaluate("""()=>{
        localStorage.removeItem('tbs.v1.schedules');
        localStorage.setItem('tbs.v1.settings',JSON.stringify({showCheck:true,showBags:true,black:true,all:true}));
    }""")
    mobile.set_viewport_size(dict(width=411,height=856))
    mobile.reload()
    mobile.wait_for_selector('.flight')
    assert mobile.locator('.flight').count()==24
    assert mobile.locator('#direction button').all_text_contents()==['Both','Arrivals','Departures']
    assert not re.search(r'\b(ARR|DEP)\b',mobile.locator('main').inner_text())
    assert 'To TLV' in mobile.locator('.flight').first.inner_text()
    assert 'From GYD' in mobile.locator('.flight').nth(1).inner_text()
    assert 'Actual 12:41' in mobile.locator('.flight').first.inner_text()
    slate='rgb(48, 59, 73)'
    color='el=>getComputedStyle(el).backgroundColor'
    assert mobile.locator('.tile .airline-mark').first.evaluate(color)==slate
    seen=[]
    for mode in ('compact','normal','comfortable'):
        mobile.click('#options')
        mobile.select_option('#density',mode)
        mobile.click('#prefs .primary')
        mobile.evaluate('window.scrollTo(0,0)')
        n=mobile.locator('.flight').evaluate_all("els=>els.filter(e=>e.getBoundingClientRect().bottom<=innerHeight).length")
        print('AMOLED',mode,'full flights',n,flush=True)
        seen.append(n)
        capture(mobile,'dense-'+mode)
        assert mobile.locator('.flight .meta').first.evaluate("el=>Math.max(...[...el.children].map(x=>x.offsetTop))-Math.min(...[...el.children].map(x=>x.offsetTop))<=1"),mode
        assert mobile.locator('#metrics .pill').evaluate_all("els=>els.every(el=>el.clientHeight<30)"),mode
        if mode=='normal':
            mobile.locator('.flight').first.click()
            assert 'Estimated' not in mobile.locator('#details').inner_text()
            assert 'Completed' in mobile.locator('#details').inner_text()
            assert mobile.locator('#logo').evaluate(color)==slate
            capture(mobile,'finished')
            # When no airline image is available, a local asset exercises the
            # same image-load listener and zoom without relying on TAV.
            mobile.evaluate("""async()=>{
                const logo=document.getElementById('logo');
                const original=logo.querySelector('img');
                if(original)try{await original.decode()}catch{}
                if(!logo.disabled||original?.naturalWidth)return;
                const image=new Image();
                logo.querySelector('.airline-mark').replaceChildren(image);
                image.src='./icon-192.png';
                await image.decode();
            }""")
            mobile.click('#logo')
            assert mobile.locator('#logo.zoom').evaluate(color)==slate
            capture(mobile,'tail-zoom')
            mobile.click('#logo')
            mobile.click('#close')
    assert seen[0]>seen[1]>seen[2]>=4,seen
    mobile.click('#options')
    mobile.select_option('#density','compact')
    mobile.click('#prefs .primary')
    # The first arrival gets a gate, the departure is moved, and another
    # departure loses its gate. Only an actual change gets a right arrow.
    revisions=[dict(r) for r in finished]
    revisions[0]['data']=revisions[0]['data'].replace('"gate": ""','"gate": "100B"',1)
    revisions[1]['data']=revisions[1]['data'].replace('"gate": "102"','"gate": "104"',1).replace('"gate": "102"','"gate": ""',1)
    mobile.evaluate(provide_data,[revisions,revisions])
    mobile.click('#sync')
    mobile.wait_for_selector('.change')
    assert mobile.locator('.change').all_text_contents()==['Gate 102 → 104','Gate assigned · 100B','Gate 102 → Not listed']
    assert mobile.locator('.change > svg').count()==3 and mobile.locator('.transition svg').count()==2
    capture(mobile,'yellow-notices')
    def show_changes(enabled):
        mobile.click('#options')
        if not mobile.is_visible('#showChanges'):
            mobile.locator('details:has(#showChanges) summary').click()
        assert mobile.is_checked('#showChanges')!=enabled
        mobile.set_checked('#showChanges',enabled)
        mobile.click('#prefs .primary')
    show_changes(False)
    assert mobile.locator('.change').count()==0
    assert '104' in mobile.locator('.flight .meta').first.inner_text()
    capture(mobile,'changes-hidden')
    show_changes(True)
    assert mobile.locator('.change').count()==3
    show_changes(False)
    mobile.reload()
    mobile.wait_for_selector('.flight')
    assert not mobile.is_checked('#showChanges')
    assert mobile.locator('.change').count()==0
    mobile.click('#inbox')
    assert 'Gate 102 → 104' in mobile.locator('#extra').inner_text()
    print('PASS row changes hide, restore, persist and preserve history',flush=True)
    print('PASS dark tail tiles, zoom, gate assignment and vector transitions',flush=True)
    android.close()
    page=context.new_page()
    errors=[]
    page.on('pageerror',lambda err:errors.append(str(err)))
    page.on('console',lambda msg: print(msg.text[:180]) if msg.type=='error' else None)
    page.set_default_timeout(12000)
    context.add_init_script("""Object.defineProperty(navigator,"userAgent",{value:"iPhone Safari"})""")
    page.clock.set_fixed_time('2026-12-16T15:00:00Z')
    page.goto('http://127.0.0.1:%d/docs/'%server.server_port)
    page.wait_for_selector('.flight')
    page.wait_for_function('!!navigator.serviceWorker.controller')
    page.click('#install')
    page.wait_for_function("document.querySelector('#storage').innerText.includes('Ready')")
    assert 'Add to Home Screen' in page.locator('#steps').inner_text()
    capture(page,'install')
    # Once WebKit is controlled by a worker, requests can bypass Playwright routes.
    # Supply the two date ranges inside the page for the explicit offline download.
    fixtures=[[fixture(arr,date) for arr in (True,False)] for date in ('16.12.2026','17.12.2026')]
    page.evaluate(provide_data,fixtures)
    page.add_init_script('('+provide_data+')('+json.dumps(fixtures)+')')
    capture(page,'offline-setup')
    page.click('#prepare')
    page.wait_for_function("document.querySelector('#result').textContent.includes('Both schedules saved')")
    page.evaluate("""() => {
        let event=new Event('beforeinstallprompt',{cancelable:true});
        event.prompt=async()=>{window.prompted=true};
        event.userChoice=Promise.resolve({outcome:'dismissed'});
        window.dispatchEvent(event);
    }""")
    page.click('#setup .bar button')
    page.click('#install')
    assert page.is_hidden('#setup')
    assert page.evaluate("window.prompted")
    assert page.is_hidden('#upgrade')
    page.click('#options')
    page.wait_for_selector('#checkApp:enabled')
    # Publish an actual replacement. Reload through the app, then verify that
    # the new shell still has the schedules and detects a no-op update.
    # Keep an optional image request open across a replacement. The worker
    # must abort the image before the server responds, even if offline.
    page.evaluate("""()=>{
        const img=new Image();
        img.onerror=()=>window.tailStopped=true;
        img.src='/stalled-tail.png';
        window.pendingLogo=img;
    }""")
    assert stalled.wait(4),'The delayed image request never reached the test server'
    Handler.upgrade=True
    page.click('#checkApp')
    try:
        page.wait_for_function("!document.querySelector('#upgrade').hidden",timeout=25000)
    except Exception:
        print(page.evaluate("""async()=>{const r=await navigator.serviceWorker.ready;
          return [document.querySelector('#appState').textContent,await caches.keys(),
                  r.installing?.state,r.waiting?.state,r.active?.state]}"""))
        raise
    page.wait_for_function("document.querySelector('#checkApp').textContent==='Reload'")
    assert page.evaluate("async()=> (await caches.keys()).some(k=>k.includes('-shell-test-'))")
    page.wait_for_function("window.tailStopped===true",timeout=8000)
    release.set()
    print('PASS slow tail timed out and the update activated',flush=True)
    capture(page,'upgrade')
    with page.expect_navigation(wait_until='domcontentloaded'):
        page.click('#checkApp')
    page.wait_for_selector('.flight')
    assert page.is_hidden('#upgrade')
    assert page.evaluate("JSON.parse(localStorage.getItem('tbs.v1.schedules')).length===2")
    page.click('#options')
    page.wait_for_selector('#checkApp:enabled')
    page.click('#checkApp')
    page.wait_for_function("document.querySelector('#appState').textContent==='Up to date'",timeout=25000)
    page.click('#prefs .primary')
    print('PASS replacement activated, reload retained both schedules, no pending update')
    page.evaluate("window.dispatchEvent(new Event('appinstalled'))")
    assert page.is_hidden('#install')
    assert page.locator('.flight').count()==8
    assert page.is_hidden('#android')
    for width in (320,390,768):
        page.set_viewport_size(dict(width=width,height=844))
        dimensions=[]
        for mode in ('compact','normal','comfortable'):
            page.click('#options')
            page.select_option('#density',mode)
            page.click('#prefs .primary')
            dimensions.append(page.evaluate("""() => ['.flight','#sticky','.flight .pill'].map(
                k=>document.querySelector(k).getBoundingClientRect().height)"""))
            assert page.evaluate('document.documentElement.scrollWidth<=innerWidth')
        print('Width',width,'row/summary/badge sizes',dimensions,flush=True)
        for low,mid,high in zip(*dimensions):assert low<mid<high,(width,dimensions)
    page.set_viewport_size(dict(width=390,height=844))
    page.click('#options')
    page.select_option('#density','normal')
    page.click('#prefs .primary')
    capture(page,'board')
    assert 'In 3h 35m' in page.locator('.flight').first.inner_text()
    assert page.evaluate('''async()=>{
      const {countdown,duration}=await import('./lang.js');
      return duration(-75)==='1h 15m'&&duration(1500)==='1d 1h'&&duration(0)==='0m'&&
        countdown(10,10)==='Due now'&&countdown(0,60000)==='Past 1m'&&countdown(1,0)==='In 1m';
    }''')
    page.click('#direction button:nth-child(2)')
    assert page.locator('#counts .pill').all_text_contents()==['+1']*6
    page.click('[data-status="DEP-boarding"]')
    assert page.locator('.flight').count()==1
    assert 'BOARDING' in page.locator('.flight').inner_text()
    assert 'To SHJ' in page.locator('.flight').inner_text()
    page.click('#reset')
    page.click('#groups')
    page.locator('.hour').first.click()
    assert page.locator('.flight').count()==4
    page.locator('.hour').first.click()
    page.click('#groups')
    page.click('#outlook')
    capture(page,'outlook')
    assert 'Published schedule' in page.locator('#infoText').inner_text()
    assert page.locator('#chart button:enabled').count()>0
    page.locator('#chart button:enabled').first.click()
    assert page.locator('.flight').count()==4
    page.click('#reset')
    page.locator('.flight').first.click()
    capture(page,'details')
    assert '+1h 15m' in page.locator('#details').inner_text()
    assert 'Counted as' in page.locator('#details').inner_text()
    page.evaluate("Object.defineProperty(window,'Notification',{value:undefined,configurable:true})")
    page.click('#annotateFlight')
    page.fill('#note','Night <crew>')
    page.fill('#seats','150')
    page.click('#annotate')
    assert 'Night <crew>' in page.locator('#details').inner_text()
    assert '120 (80%)' in page.locator('#details').inner_text()
    page.click('#pin')
    assert 'Alerts in app only' in page.locator('#pinState').inner_text()
    page.click('#alarm')
    assert 'Alerts in app only' in page.locator('#extra').inner_text()
    page.click('#extra .bar button')
    page.click('#pin')
    # Test permission workflows without sending system notifications.
    page.evaluate('''() => {
      window.permissionRequests=0;
      Object.defineProperty(window,'Notification',{configurable:true,value:{
        permission:'default',requestPermission:async()=>{window.permissionRequests++;return Notification.permission='denied'}
      }});
      Object.defineProperty(ServiceWorkerRegistration.prototype,'showNotification',{configurable:true,value:async()=>{}});
    }''')
    page.click('#pin')
    assert page.evaluate('window.permissionRequests')==1
    assert 'site settings' in page.locator('#pinState').inner_text()
    capture(page,'denied')
    page.click('#pin')
    page.click('#pin')
    assert page.evaluate('window.permissionRequests')==1
    page.evaluate("Notification.permission='granted';window.dispatchEvent(new Event('focus'))")
    assert 'Notifications on' in page.locator('#pinState').inner_text()
    page.click('#close')
    page.click('#reports')
    capture(page,'report')
    assert '120 (80%)' in page.locator('#extra').inner_text()
    with page.expect_download() as csv:
        page.click('#csv')
    assert 'G9298' in csv.value.path().read_text()
    with page.expect_download() as excel:
        page.click('#excel')
    import xml.etree.ElementTree as ET
    ET.parse(excel.value.path())
    page.click('#extra .bar button')
    page.click('#stars')
    assert page.locator('.flight').count()==1
    page.evaluate("""async () => {
        const original=window.fetch;
        window.fetch=async(url,opts)=>{
            const response=await original(url,opts);
            if(!String(url).endsWith('/flights'))return response;
            const body=await response.json();
            body.data=body.data.replace('102','111').replace('ON TIME','DELAYED').replace('22:35','22:55');
            return new Response(JSON.stringify(body));
        }
    }""")
    page.click('#options')
    page.locator('details:has(#showChanges) summary').click()
    page.uncheck('#showChanges')
    page.click('#prefs .primary')
    page.locator('.flight').first.click()
    assert '102' in page.locator('#details').inner_text()
    page.evaluate("document.querySelector('#sync').click()")
    page.wait_for_function("document.querySelector('#details').textContent.includes('111')")
    page.click('#close')
    assert page.locator('.change').count()==0
    assert '111' in page.locator('#alerts').inner_text()
    page.click('#options')
    page.check('#showChanges')
    page.locator('details:has(#showChanges) summary').click()
    page.click('#prefs .primary')
    page.wait_for_selector('.change')
    assert 'Gate 102 → 111' in page.locator('.change').text_content()
    assert '↻' not in page.locator('.change').text_content()
    assert page.locator('.change .transition svg').count()==3
    assert page.locator('.tile .airline-mark').first.evaluate(color)==slate
    assert '111' in page.locator('#alerts').inner_text()
    page.click('#stars')
    page.click('#inbox')
    capture(page,'changes')
    assert 'Gate 102 → 111' in page.locator('#extra').inner_text()
    page.click('#mark')
    page.click('#extra .bar button')
    assert 'Changes · 0' in page.locator('#inbox').inner_text()
    page.fill('#query','G9301')
    assert page.locator('#counts .pill').all_text_contents()==['+1']*6
    assert 'Matches 2' in page.locator('#matches').inner_text()
    page.fill('#query','')
    assert 'Remaining 2' in page.locator('#counts').inner_text()
    page.locator('.flight').first.click()
    assert page.locator('.route b').all_text_contents()==['TBS','SHJ']
    page.click('#close')
    page.click('#direction button:last-child')
    assert page.locator('.flight').count()==4
    page.click('#scope')
    assert page.locator('.flight').count()==6
    page.fill('#query','G9298')
    assert page.locator('.flight').count()==1
    page.fill('#query','')
    # Simulate an explicit API failure even when WebKit delegates HTTP to the worker.
    page.evaluate('''() => {
        const original=window.fetch;
        window.fetch=(url,opts)=>String(url).endsWith('/flights')?
            Promise.resolve(new Response('',{status:503})):original(url,opts);
    }''')
    page.click('#sync')
    page.wait_for_function("document.querySelector('#notice').textContent.includes('failed')")
    assert page.locator('.flight').count()==6
    url=page.url
    page.close()
    server.shutdown()
    server.server_close()
    if sys.argv[1]=='webkit':
        # WebKit's network emulation aborts navigation before the worker.
        # The origin is already shut down. Disable API access for the new page.
        context.unroute_all()
        context.add_init_script("""Object.defineProperty(navigator,'onLine',{value:false});
            window.fetch=()=>Promise.reject(new TypeError('offline'));""")
    else:
        context.set_offline(True)
    context.add_init_script("Object.defineProperty(navigator,'standalone',{value:true})")
    page=context.new_page()
    page.on('pageerror',lambda err:errors.append(str(err)))
    page.set_default_timeout(12000)
    page.clock.set_fixed_time('2026-12-16T15:00:00Z')
    page.goto(url,wait_until='domcontentloaded')
    assert page.is_hidden('#install')
    page.wait_for_selector('.flight')
    assert page.locator('.flight').count()==6
    page.set_viewport_size({'width':320,'height':660})
    assert page.locator('.flight').first.bounding_box()['y']<600
    assert page.locator('.airline-mark svg').first.count()==1
    assert page.evaluate('document.documentElement.scrollWidth<=320')
    assert page.evaluate("""async()=>{
      const {config,validate,quiet,spreadsheet}=await import('./duty.js');
      const {parse,changes,shouldAlert,spans}=await import('./data.js');
      const p={startMin:590,lastMin:590,lead:137,refreshMin:2,arrival:45,muteFrom:1380,muteTo:420,retention:0,load:80,density:'compact'};
      const r={sector:1,mine:4,away:0,first:'',last:'',anchor:'2026-12-17'};
      const data=config(p,r,{'D:SHJ':100});
      if(validate(data).settings.lead!==137||!data.settings.showChanges)return false;
      data.settings.showChanges=false;
      if(validate(data).settings.showChanges!==false)return false;
      delete data.settings.showChanges;
      if(validate(data).settings.showChanges!==true)return false;
      data.settings.showChanges='false';
      try{validate(data);return false}catch{}
      delete data.settings.showChanges;
      data.settings.lead=0;
      try{validate(data);return false}catch{}
      const t=parse("17.12.2026 00:01");
      if(!quiet(p,t)||quiet(p,parse("17.12.2026 07:00")))return false;
      if(!spans({arr:true,t,state:'time'},p,t+40*60000,t+60*60000))return false;
      const before={t,actual:null,est:null},f={t,est:t+900000,actual:t+600000};
      const fields=changes(before,f);
      return shouldAlert(fields,{delay:15,actualDelay:12},f)&&!shouldAlert(fields,{delay:16,actualDelay:12},f)&&shouldAlert(fields,{delay:16,actualDelay:10},f)
        &&spreadsheet([['=1+2']],false).includes("'=1+2");
    }""")
    capture(page,'offline')
    assert 'Offline 19:00' in page.locator('#stamp').inner_text()
    assert 'Saved' in page.locator('.flight').first.inner_text()
    page.clock.set_fixed_time('2026-12-16T19:00:00Z')
    page.evaluate("document.dispatchEvent(new Event('visibilitychange'))")
    page.wait_for_function("document.querySelector('.flight').innerText.includes('Past 5m')")
    assert 'DELAYED' in page.locator('.flight').first.inner_text()
    assert 'Remaining 2' in page.locator('#counts').inner_text()
    page.clock.set_fixed_time('2026-12-16T20:01:00Z')
    page.evaluate("document.dispatchEvent(new Event('visibilitychange'))")
    assert '16/12 19:00' in page.locator('#stamp').inner_text()
    assert '16/12 · 16/12' not in page.locator('.day').first.inner_text()
    capture(page,'midnight')
    page.clock.set_fixed_time('2026-12-16T15:00:00Z')
    page.evaluate("document.dispatchEvent(new Event('visibilitychange'))")
    assert 'Sector 4' in page.locator('#shift button').first.inner_text()
    assert 'Sector 1' in page.locator('#shift button').last.inner_text()
    page.click('#calendar')
    capture(page,'calendar')
    assert '20/12 10:00' in page.locator('#mine').inner_text()
    assert page.locator('.calendar-value b').inner_text()=='16/12/2026'
    page.fill('#chosen','2026-12-31')
    assert page.locator('.calendar-value b').inner_text()=='31/12/2026'
    assert '31/12 10:00' in page.locator('#preview').inner_text()
    page.click('#config')
    assert page.locator('#anchor').input_value()=='2026-12-17'
    assert page.locator('.calendar-value b').first.inner_text()=='17/12/2026'
    page.select_option('#away','1')
    page.fill('#first','2027-06-01')
    page.fill('#last','2027-06-30')
    assert page.locator('#sector').bounding_box()['width'] >= page.locator('select#mine').bounding_box()['width']
    assert page.locator('#extra').evaluate('d=>d.scrollWidth<=d.clientWidth+1')
    assert page.locator('#last').evaluate("d=>getComputedStyle(d).opacity==='0'")
    capture(page,'rotation')
    assert page.locator('.calendar-value b').all_text_contents()==['17/12/2026','01/06/2027','30/06/2027']
    page.click('#extra .bar button')
    assert page.evaluate("""async()=>{
      const {period,sectorAt,dutyDate,parse,included,nextDuty,DAY}=await import('./data.js');
      const t=parse("17.12.2026 09:59"),a=period(t,false),b=period(t,true);
      if(a.end!==t+60000||b.start!==a.end||period(t+60000,false).start!==b.start)return false;
      for(const minutes of [15,120,180,360]){
        const w=period(t,false,590,590,minutes),f={arr:false,t:parse("17.12.2026 09:50")+minutes*60000};
        if(!included(f,w)||!included(f,b)||included({...f,t:f.t+60000},w))return false;
      }
      const d=dutyDate(t+60000);
      for(let away=1;away<=4;away++){
        const r={sector:1,anchor:'2026-12-17',mine:away,away,first:'2026-12-21',last:'2027-01-19'};
        for(let i=4;i<34;i++){
          const cur=sectorAt(d+i*DAY,r);
          if(cur===away||i>=7&&cur!==sectorAt(d+(i-3)*DAY,r))return false;
        }
        if(nextDuty(d+3*DAY,r)<d+34*DAY)return false;
      }
      return true;
    }""")
    page.click('#shift button:last-child')
    assert page.locator('.flight').count()==6
    assert 'Tomorrow' in page.locator('.day').first.inner_text()
    page.locator('.flight').first.click()
    assert page.locator('.route b').all_text_contents()==['TBS','SHJ']
    page.click('#close')
    page.click('#shift button:first-child')
    assert page.locator('.flight').count()==6
    # Both cached shifts work without a network, including saved filters and overrides.
    page.click('#handover')
    assert page.locator('.flight').count()==12
    assert page.locator('.boundary').count()==2
    page.click('#shared')
    assert page.locator('.flight').count()==0
    page.click('#handover')
    page.click('#filters')
    page.fill('#fname','Late')
    page.check('#late')
    page.select_option('#fdir',index=2)
    page.click('#create')
    assert page.locator('.flight').count()==6
    page.click('#reset')
    page.click('[data-preset="0"]')
    assert page.locator('.flight').count()==6
    page.click('#reset')
    page.click('#options')
    page.locator('#prefs summary').first.click()
    page.click('#rules')
    page.select_option('#kind','A')
    page.fill('#code','G9')
    page.fill('#minutes','90')
    page.click('#put')
    assert '19:50' in page.locator('.flight').first.inner_text()
    page.fill('#code','SHJ')
    page.fill('#minutes','150')
    page.click('#put')
    assert '18:50' in page.locator('.flight').first.inner_text()
    page.click('#extra .bar button')
    page.locator('#prefs summary').nth(1).click()
    page.uncheck('#showGate')
    page.click('#prefs .primary')
    assert '111' not in page.locator('.flight .meta').first.inner_text()
    page.click('#options')
    capture(page,'options')
    assert page.locator('#startMin').input_value()=='09:50'
    page.fill('#startMin','9:50')
    assert page.locator('#startMin').input_value()=='09:50'
    page.fill('#startMin','2460')
    assert not page.locator('#startMin').evaluate('el=>el.checkValidity()')
    page.fill('#startMin','0950')
    assert page.locator('#startMin').input_value()=='09:50'
    page.select_option('#density','compact')
    page.check('#black')
    page.fill('#lead','180')
    page.fill('#startMin','10:15')
    page.fill('#lastMin','10:45')
    page.select_option('#language','ka')
    page.wait_for_selector('html[lang=ka] .flight')
    assert page.locator('#period').inner_text()=='16/12 10:00 → 17/12 10:00'
    assert 'დარჩა' in page.locator('#counts').inner_text()
    assert 'ჩამოფრენები' in page.locator('#direction').inner_text()
    assert 'გაფრენები' in page.locator('#direction').inner_text()
    assert 'იგვიანებს' in page.locator('.flight').first.inner_text()
    assert page.locator('html.black[data-density=compact]').count()==1
    assert page.locator('#lead').input_value()=='180'
    for width in (320,360,390,768):
        page.set_viewport_size(dict(width=width,height=740))
        assert page.evaluate('document.documentElement.scrollWidth<=innerWidth')
        assert page.locator('.change-value').evaluate_all('''nodes=>nodes.length>=3&&nodes.every(el=>{
            const range=document.createRange();
            range.selectNodeContents(el.lastChild);
            const label=range.getBoundingClientRect(),arrow=el.querySelector('svg').getBoundingClientRect();
            return Math.abs(label.top+label.height/2-arrow.top-arrow.height/2)<5;
        })''')
    page.set_viewport_size(dict(width=360,height=780))
    capture(page,'georgian')
    for width in (320,390,600):
        page.set_viewport_size(dict(width=width,height=700))
        for opener,dialog,close in [('.flight','#details','#close'),('#calendar','#extra','#extra .bar button'),('#options','#prefs','#prefs .bar button'),('#outlook','#info','#info .bar button')]:
            page.locator(opener).first.click()
            assert page.locator(dialog).evaluate("el=>el.scrollWidth<=el.clientWidth+1"),(width,dialog)
            if width==320:
                capture(page,'ka-'+dialog[1:])
                if dialog=='#details':
                    assert page.locator('#alarm').evaluate("el=>el.clientHeight<=40")
                    page.evaluate("document.querySelector('#details').scrollTop=1000")
                    assert page.locator('#close').evaluate("el=>el.getBoundingClientRect().top>=el.closest('dialog').getBoundingClientRect().top-1")
            page.click(close)
    print('PASS offline clock transitions, notifications, update checks and Georgian dialogs',flush=True)
    assert not errors,errors
    browser.close()
