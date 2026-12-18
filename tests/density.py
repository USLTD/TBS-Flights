"""Measure actual Android ListView children across settings changes and a cold start."""
import os, pathlib, re, subprocess, time, xml.etree.ElementTree as ET

package='ge.usltd.tbsflights'
shots=pathlib.Path(os.environ.get('RUNNER_TEMP','/tmp'))/'tbs-ui'
shots.mkdir(exist_ok=True)

def capture(name):
    time.sleep(.3)
    (shots/(name+'.png')).write_bytes(subprocess.check_output(['adb','exec-out','screencap','-p'],timeout=20))

def wait_for_text(text):
    for _ in range(5):
        root=screen()
        for n in root.iter('node'):
            if text in n.get('text',''):return n
    raise AssertionError((text,[n.get('text') for n in root.iter('node') if n.get('text')]))

def visible(name):
    for _ in range(4):
        if any(n.get('text','').casefold()==name.casefold() for n in screen().iter('node')):return
        adb('input','swipe',520,1720,520,760,350)
    find(name)

def adb(*args):
    return subprocess.check_output(['adb','shell',*map(str,args)],timeout=25,text=True)

def screen():
    adb('uiautomator','dump','/data/local/tmp/board.xml')
    return ET.fromstring(adb('cat','/data/local/tmp/board.xml'))

def find(name):
    for _ in range(5):
        root=screen()
        for n in root.iter('node'):
            if name.casefold() in [n.get(k,'').casefold() for k in ('text','content-desc')]:
                return n
        time.sleep(.5)
    raise AssertionError((name,[n.get('text') for n in root.iter('node') if n.get('text')]))

def bounds(n):
    return list(map(int,re.findall(r'\d+',n.get('bounds'))))

def tap(name):
    x,y,r,b=bounds(find(name))
    adb('input','tap',(x+r)//2,(y+b)//2)

def launch():
    adb('am','force-stop',package)
    adb('am','start','-W','-n',package+'/.MainActivity')

def measure():
    for _ in range(5):
        root=screen()
        for row in root.findall(".//node[@class='android.widget.ListView']/node"):
            if any('G9298' in n.get('text','') for n in row.iter()):
                x,y,r,b=bounds(row)
                return b-y
    raise AssertionError([n.get('text') for n in root.iter('node') if n.get('text')])

launch()
normal=measure()
capture('normal')
# Report must be reachable without first guessing a sideways gesture.
assert bounds(find('Report'))[2] <= 1080
for mode in ['Compact','Comfortable','Normal']:
    tap('Options')
    if mode=='Compact':capture('options')
    tap(mode)
    tap('Apply')
    time.sleep(1)
    height=measure()
    capture(mode.lower())
    launch()
    restored=measure()
    print(mode,'row px',height,'after restart',restored,flush=True)
    assert height==restored
    if mode=='Compact':assert height<normal
    if mode=='Comfortable':assert height>normal
    if mode=='Normal':assert height==normal

# Both fixture responses include the same 11:50 departure. Its passenger
# window opens at 09:50, during the overlap with the first shift.
tap('Options')
tap('Check-in')
tap('AMOLED black')
tap('Apply')
time.sleep(1)
tap('Two-duty timeline')
find('Remaining 3')
tap('Shared flights only')
find('Matches 1')
find('Remaining 3')
find('Both duties')
assert find('Scheduled 11:50').get('text')=='11:50'
assert find('Opening 09:50').get('text')=='09:50'
x0,_,x1,_=bounds(find('Check-in 30'))
assert 0<x1-x0<240, (x0,x1)
find('Gate 101')
find('To SHJ')
find('Arrivals')
find('Departures')
assert bounds(find('Check-in 30'))[1]==bounds(find('Gate 101'))[1]
find('Filters')
find('Report')
capture('shared')
print('PASS distinct clock values and compact counter',flush=True)
flight=next(n for n in screen().iter('node') if 'G9999' in n.get('text',''))
x,y,r,b=bounds(flight)
adb('input','swipe',(x+r)//2,(y+b)//2,(x+r)//2,(y+b)//2,800)
find('Share')
find('Pin flight')
tap('Copy number')
print('PASS shared departure deduplication, independent totals and quick actions',flush=True)


# A first pin requests permission. Dismissal/denial must keep the pin,
# background job and in-app history. Verify the allowed state after a grant.
tap('Scheduled 11:50')
find('Counted as')
find('SHJ')
wait_for_text('09:50 – 11:50')
find('Gate 102')
capture('route')
print('PASS open details follow a gate change without closing',flush=True)
visible('Pin flight')
tap('Pin flight')
root=screen()
deny=next((n for n in root.iter('node') if 'permission_deny_button' in n.get('resource-id','')),None)
assert deny is not None,[n.get('text') for n in root.iter('node')]
capture('notification-permission')
x,y,r,b=bounds(deny)
adb('input','tap',(x+r)//2,(y+b)//2)
visible('Alerts')
tap('Alerts')
wait_for_text('Notifications off')
capture('denied')
assert package+'/.WatchJob' in adb('dumpsys','jobscheduler')
adb('pm','grant',package,'android.permission.POST_NOTIFICATIONS')
launch()
find('Check-in 30')
tap('Check-in 30')
visible('Alerts')
tap('Alerts')
wait_for_text('Notifications on')
capture('allowed')
print('PASS first pin, denied and granted notification states, persistent network job',flush=True)

launch()
adb('cmd','connectivity','airplane-mode','enable')
adb('svc','wifi','disable')
time.sleep(2)
launch()
wait_for_text('Offline')
find('Remaining 2')
wait_for_text('Saved')
capture('offline')
adb('cmd','connectivity','airplane-mode','disable')
adb('svc','wifi','enable')
time.sleep(5)
find('Remaining 2')
print('PASS cold-start offline cache',flush=True)

tap('App updates')
wait_for_text('Update check failed')
tap('Include prereleases')
find('Download')
capture('update')
tap('Download')
find('Install')
wait_for_text('Verified and saved')
capture('verified')
tap('Install')
time.sleep(1)
capture('install-settings')
adb('input','keyevent',4)
wait_for_text('APK saved')
find('Install')
launch()
tap('Update available')
wait_for_text('SHA-256 verified')
find('Install')
capture('cached')
print('PASS verified APK, install settings, cached retry after restart',flush=True)


launch()
tap('Options')
tap('ქართული')
tap('Apply')
time.sleep(1)
wait_for_text('დარჩა')
find('ანგარიში')
capture('ka')
adb('wm','size','840x1850')
launch()
wait_for_text('დარჩა')
for label in ['ანგარიში','ფილტრები','ცვლილებები']:
    x,y,r,b=bounds(wait_for_text(label))
    assert 0<=x<r<=840 and 0<=y<b<=1850 and r-x>=110,(label,x,y,r,b)
capture('ka-narrow')
print('PASS English and Georgian controls at 411 dp and Georgian at 320 dp',flush=True)


# Match the supplied all-flights AMOLED board. Count whole ListView rows,
# excluding any partly visible item at the bottom of the viewport.
adb('wm','size','1080x2400')
seen=[]
for style,name in enumerate(['compact','normal','comfortable']):
    adb('am','force-stop',package)
    adb('am','start','-W','-n',package+'/.MainActivity','--ei','sample',style)
    wait_for_text('LY5108')
    find('From GYD')
    find('To TLV')
    find('Actual 12:41')
    root=screen()
    items=root.findall(".//node[@class='android.widget.ListView']/node")[1:]
    h=[bounds(n)[3]-bounds(n)[1] for n in items]
    count=sum(i>=h[0]-1 for i in h)
    seen.append(count)
    print('AMOLED',name,'full flights',count,'heights',h,flush=True)
    assert not any(n.get('text') in ('ARR','DEP') for n in root.iter('node'))
    capture('dense-'+name)
    if name=='normal':
        tap('LY5108')
        find('Completed')
        find('12:41')
        capture('finished')
        # The remote tail is optional, including in the offline emulator.
        logo=find('Expand airline logo · LY Airlines')
        if logo.get('enabled')=='true':
            tap('Expand airline logo · LY Airlines')
            find('Close')
            capture('tail-zoom')
            tap('Close')
        tap('Close flight details')
assert seen[0]>seen[1]>seen[2]>=4,seen

# Exercise the real refresh diff against the preceding cached schedule.
for stage in (3,4):
    adb('am','force-stop',package)
    adb('am','start','-W','-n',package+'/.MainActivity','--ei','sample',stage)
    if stage==3:
        wait_for_text('Gate 102 → Not listed')
    else:
        wait_for_text('Gate assigned · 100B')
        wait_for_text('Gate 102 → 104')
        wait_for_text('Status 1:14 HRS DELAYED → GO TO GATE')
        assert all('↻' not in n.get('text','') and '— →' not in n.get('text','') for n in screen().iter('node'))
        capture('yellow-notices')
        print('PASS gate removal, assignment, reassignment and status notice',flush=True)

# Hide and restore this refresh's changes without modifying the flight data.
option='Show changes on rows'
tap('Options')
assert find(option).get('checked')=='true'
tap(option)
capture('changes-option')
tap('Apply')
find('Gate 104')
assert not any('→ 104' in n.get('text','') or 'Gate assigned' in n.get('text','') for n in screen().iter('node'))
capture('changes-hidden')
tap('Options')
assert find(option).get('checked')=='false'
tap(option)
tap('Apply')
wait_for_text('Gate 102 → 104')
wait_for_text('Gate assigned · 100B')
tap('Options')
tap(option)
tap('Apply')
find('Gate 104')
adb('am','force-stop',package)
adb('am','start','-W','-n',package+'/.MainActivity','--ei','sample',4)
wait_for_text('LY5108')
tap('Options')
assert find(option).get('checked')=='false'
print('PASS row changes hide, restore and persist across restart',flush=True)
