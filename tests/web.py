"""Mobile board integration test with deterministic SOAP fixtures and no live TAV calls."""
import http.server, json, sys, threading
from playwright.sync_api import sync_playwright

class Handler(http.server.SimpleHTTPRequestHandler):
    def log_message(self,*args): pass

def respond(route):
    headers={'Access-Control-Allow-Origin':'*','Access-Control-Allow-Headers':'authorization,content-type','Access-Control-Allow-Methods':'POST'}
    if route.request.method=='OPTIONS':
        return route.fulfill(status=204,headers=headers)
    arr='>ARR<' in route.request.post_data
    rows=[]
    for i,status in enumerate(['ON TIME','GATE CLOSED','BOARDING','COUNTER OPEN','FINAL CALL','CANCELLED']):
        rows.append(dict(afskey=str(i),flightLeg='ARRIVAL' if arr else 'DEPARTURE',
            airlineIata='G9',flightNumber=str(298+i),airlineName='Air Arabia',
            stad='16.12.2026 21:20',etad='16.12.2026 22:35',gate='102',
            path=dict(origin=dict(originIata='SHJ',originEn='SHARJAH'),destination=dict(destinationIata='SHJ',destinationEn='SHARJAH')),
            remark={'remarkEn':status}))
    payload='<Envelope><return>'+json.dumps(dict(flights=rows))+'</return></Envelope>'
    route.fulfill(json=dict(result=True,data=payload),headers=headers)

server=http.server.ThreadingHTTPServer(('127.0.0.1',0),Handler)
threading.Thread(target=server.serve_forever,daemon=True).start()
with sync_playwright() as pw:
    browser=getattr(pw,sys.argv[1]).launch()
    context=browser.new_context(viewport={'width':390,'height':844},is_mobile=True,has_touch=True)
    context.route('**/flights',respond)
    context.route('**/airlines-new/**',lambda route: route.abort())
    page=context.new_page()
    errors=[]
    page.on('pageerror',lambda err:errors.append(str(err)))
    page.on('console',lambda msg: print(msg.text[:180]) if msg.type=='error' else None)
    page.set_default_timeout(12000)
    page.clock.set_fixed_time('2026-12-16T15:00:00Z')
    page.goto('http://127.0.0.1:%d/docs/'%server.server_port)
    page.wait_for_selector('.flight')
    page.wait_for_function('!!navigator.serviceWorker.controller')
    assert page.locator('.flight').count()==8
    assert 'Remaining 2' in page.locator('#counts').inner_text()
    page.locator('.flight').first.click()
    assert page.locator('.route b').all_text_contents()==['SHJ','TBS']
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
    server.shutdown()
    server.server_close()
    if sys.argv[1]=='webkit':
        # WebKit's network emulation aborts navigation before the worker.
        # The origin is already shut down. Disable API access for the new page.
        context.unroute_all()
        page.add_init_script("""Object.defineProperty(navigator,'onLine',{value:false});
            window.fetch=()=>Promise.reject(new TypeError('offline'));""")
    else:
        context.set_offline(True)
    page.reload(wait_until='domcontentloaded')
    page.wait_for_selector('.flight')
    assert page.locator('.flight').count()==6
    page.set_viewport_size({'width':320,'height':660})
    assert page.evaluate('document.documentElement.scrollWidth<=320')
    page.click('#shift button:last-child')
    assert page.locator('.flight').count()==0
    page.click('#shift button:first-child')
    assert page.locator('.flight').count()==6
    assert not errors,errors
    browser.close()
