#!/usr/bin/env python3
"""Read-only TAV flight endpoint probes. No credentials printed or saved to output."""
import argparse, datetime as dt, html, json, re, sys, urllib.request, urllib.error, xml.etree.ElementTree as ET
from pathlib import Path
from xml.sax.saxutils import escape
ROOT=Path(__file__).resolve().parent
KEY=re.search(r'PUBLIC_KEY\s*=\s*"([^"]+)"', (ROOT/'app/src/main/java/ge/usltd/tbsflights/TavApi.java').read_text()).group(1)
ENDPOINT='https://flightinfo.tavtechnologies.aero/flights'
TZ=dt.timezone(dt.timedelta(hours=4))
class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs): return None
opener=urllib.request.build_opener(NoRedirect())
def soap(method,fields):
    return ('<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:ser="http://services.ws.fi.tav.aero"><soapenv:Header/><soapenv:Body><ser:'+method+'>'+''.join(f'<{k}>{escape(v)}</{k}>' for k,v in fields.items())+'</ser:'+method+'></soapenv:Body></soapenv:Envelope>')
def parse_date(value):
    for fmt in ('%d.%m.%Y %H:%M','%d.%m.%Y %H:%M:%S'):
        try:return dt.datetime.strptime(value,fmt).replace(tzinfo=TZ)
        except (ValueError,TypeError):pass
    return None
def decode_mobile(body):
    if not isinstance(body,dict) or body.get('result') is not True:raise ValueError('TAV result not true')
    payload=body.get('data')
    if isinstance(payload,str):
        value=payload.strip()
        if value.startswith('<'):
            match=re.search(r'<(?:[\w.-]+:)?return(?:\s[^>]*)?>([\s\S]*?)</(?:[\w.-]+:)?return\s*>',value)
            if not match:raise ValueError('missing SOAP return')
            value=match.group(1).strip()
            if value.startswith('<![CDATA[') and value.endswith(']]>'):value=value[9:-3]
            else:value=html.unescape(value)
        payload=json.loads(value)
    if not isinstance(payload,dict):raise ValueError('invalid flight data')
    rows=payload.get('flights')
    if isinstance(rows,dict):rows=[rows]
    if not isinstance(rows,list):raise ValueError('missing flights array')
    return rows
def probe(label,url,leg,xml=None):
    headers={'Authorization':'Token '+KEY,'Accept':'application/json','Cache-Control':'no-cache'}
    ET.fromstring(xml)
    headers['Content-Type']='application/json; charset=utf-8'
    data=json.dumps({'soapData':xml}).encode()
    req=urllib.request.Request(url,data=data,headers=headers,method='POST')
    try:
        with opener.open(req,timeout=25) as res:
            raw=res.read(8*1024*1024+1)
            status=res.status
        if len(raw)>8*1024*1024:raise ValueError('response too large')
        try:body=json.loads(raw)
        except ValueError:
            print(f'{label}: HTTP {status}, non-JSON ({len(raw)} bytes)');return None
        rows=decode_mobile(body)
        dates=[parse_date(r.get('stad')) for r in rows if isinstance(r,dict)]
        valid_dates=[d for d in dates if d]
        expected='ARRIVAL' if leg=='ARR' else 'DEPARTURE'
        wrong=sum(not isinstance(r,dict) or r.get('flightLeg')!=expected for r in rows)
        print(f'{label}: HTTP {status}, {len(rows)} rows; wrong direction={wrong}; invalid/missing schedule={len(rows)-len(valid_dates)}')
        if valid_dates:print(f'  Published schedule span: {min(valid_dates).isoformat()} to {max(valid_dates).isoformat()}')
        if not rows:print('  Empty response does not establish coverage.')
        if wrong or len(valid_dates)!=len(rows):return None
        return rows
    except urllib.error.HTTPError as e:print(f'{label}: HTTP {e.code} {e.reason}');return None
    except (OSError,ValueError) as e:print(f'{label}: {type(e).__name__}: {e}');return None

def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--range',action='store_true',help='compatibility flag; date-range test is now default')
    ap.add_argument('--next',action='store_true',help='test next shift instead of current shift')
    ap.add_argument('--from',dest='start',type=dt.date.fromisoformat)
    ap.add_argument('--to',dest='end',type=dt.date.fromisoformat)
    args=ap.parse_args()
    now=dt.datetime.now(TZ); today=now.date()
    started=now.time()>=dt.time(9,50)
    start=today+dt.timedelta(days=int(args.next and started))
    end=start+dt.timedelta(days=int(args.next or started))
    if args.start is not None or args.end is not None:
        if args.start is None or args.end is None:ap.error('--from and --to must be supplied together')
        start,end=args.start,args.end
    if not 0<=(end-start).days<=1:ap.error('range must cover one or two consecutive calendar dates')
    failed=False
    for leg in ('ARR','DEP'):
        rows=probe('getList date range '+leg,ENDPOINT,leg,soap('getList',{'code':'TBS','flightType':'','flightLeg':leg,'minStad':start.strftime('%d.%m.%Y')+' 00:00','maxStad':end.strftime('%d.%m.%Y')+' 23:59','airlineIataCode':'','flightNumber':''}))
        if rows is None:failed=True
        elif any(not start<=parse_date(r['stad']).date()<=end for r in rows):
            print('  ERROR: response contains a date outside the requested range');failed=True
    print('No response proves full future coverage. No website or legacy requests made.')
    return int(failed)
if __name__=='__main__':sys.exit(main())
