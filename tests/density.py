"""Measure actual Android ListView children across settings changes and a cold start."""
import re, subprocess, time, xml.etree.ElementTree as ET

package='ge.usltd.tbsflights'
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
for mode in ['Compact','Comfortable','Normal']:
    tap('Options')
    tap(mode)
    tap('Apply')
    time.sleep(1)
    height=measure()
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
print('PASS distinct clock values and compact counter',flush=True)
flight=next(n for n in screen().iter('node') if 'G9999' in n.get('text',''))
x,y,r,b=bounds(flight)
adb('input','swipe',(x+r)//2,(y+b)//2,(x+r)//2,(y+b)//2,800)
find('Share')
find('Pin flight')
tap('Copy number')
print('PASS shared departure deduplication, independent totals and quick actions',flush=True)
