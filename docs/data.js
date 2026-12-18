// All TAV schedule strings are local to Tbilisi (UTC+04).
const hour=3600000,day=24*hour,offset=4*hour;
export const clock=t=>new Date(t+offset).toISOString().slice(11,16);
export function date(t,year=false){
  const [y,m,d]=new Date(t+offset).toISOString().slice(0,10).split('-');
  return year?d+'.'+m+'.'+y:d+'/'+m;
}
export const stamp=t=>date(t)+' '+clock(t);
export function parse(s){
  const m=/^(\d\d)\.(\d\d)\.(\d{4}) (\d\d):(\d\d)(?::(\d\d))?$/.exec(s?.trim()||'');
  if(!m)return null;
  const [,d,mo,y,h,min,sec]=m,t=Date.UTC(+y,mo-1,+d,+h,+min,+(sec||0))-offset;
  if(+sec>59)return null;
  return date(t,true)+' '+clock(t)===m[0].slice(0,16)?t:null;
}
export const DAY=day,exchange=10*hour;
export const midnight=t=>Math.floor((t+offset)/day)*day-offset;
export const dutyDate=t=>midnight(t-exchange);
export const iso=t=>new Date(t+offset).toISOString().slice(0,10);
export const fromISO=s=>s?parse(s.split('-').reverse().join('.')+' 00:00'):null;
export function sectorAt(d,p){
  const anchor=fromISO(p.anchor),first=fromISO(p.first),last=fromISO(p.last),away=p.away;
  const normal=t=>1+(((t-anchor)/day+p.sector-1)%4+4)%4;
  if(!away||d<first||!first||!last||first<=anchor||last<first)return normal(d);
  function step(i){const n=i%4+1;return n===away?n%4+1:n}
  let active=step(normal(first-day));
  for(let n=((Math.min(d,last)-first)/day)%3;n>0;n--)active=step(active);
  return 1+(active-1+Math.max(0,(d-last)/day))%4;
}
export function nextDuty(d,p){
  const first=fromISO(p.first),last=fromISO(p.last);
  let t=d+day;
  while(sectorAt(t,p)!==p.mine)t=p.mine===p.away&&t>=first&&t<=last?last+day:t+day;
  return t;
}
export function period(now,next,startMin=590,endMin=590,minutes=120,fixed=null){
  const lead=minutes*60000,d=fixed??dutyDate(now)+(next?day:0);
  const start=d+exchange,end=start+day,handling=d+startMin*60000;
  // Compare the full advertised minute, so 09:50 qualifies and 09:51 does not.
  const lastOpening=d+day+(endMin+1)*60000,queryEnd=Math.max(end,lastOpening+lead);
  const from=date(d,true),to=date(queryEnd-1,true);
  return {start,end,d,handling,lastOpening,queryEnd,from,to,lead,key:from+'_'+to};
}
export function included(f,w){
  if(w.one)return included(f,w.one)||included(f,w.two);
  return f.arr?f.t>=w.start&&f.t<w.end:activity(f,w)<w.lastOpening&&Math.max(f.t,f.est||0)>w.handling;
}
export function state(remark,arr){
  const s=remark.trim().toUpperCase().replace(/\s+/g,' ');
  if(s==='GATE CLOSED')return 'closed';
  if(s==='COUNTER OPEN')return 'counter';
  if(s==='BOARDING')return 'boarding';
  if(['FINAL CALL','LAST CALL'].includes(s))return 'call';
  if(['CANCELLED','CANCELED'].includes(s))return 'cancel';
  if(s==='DIVERTED')return 'divert';
  if(arr?s==='LANDED':['DEPARTED','TAKEN OFF'].includes(s))return 'done';
  if(s==='GO TO GATE')return 'gate';
  if(s==='DELAYED'||/^[0-9]+:[0-5][0-9] HRS? DELAYED$/.test(s))return 'delay';
  return s==='ON TIME'?'time':'other';
}
export const open=f=>!['done','cancel','divert','closed'].includes(f.state);
export function counts(rows){
  const c={remaining:0,counter:0,boarding:0,call:0,done:0,cancel:0,divert:0};
  for(const f of rows)if(f.state!=='closed')c[Object.hasOwn(c,f.state)?f.state:'remaining']++;
  c.total=c.remaining+c.done+c.cancel+c.divert;
  return c;
}
export function unpack(body,leg,w){
  if(body.result!==true)throw Error('TAV rejected the request');
  let data=body.data;
  if(typeof data==='string'){
    if(data.trim().startsWith('<')){
      if(/<!DOCTYPE/i.test(data))throw Error('Invalid response');
      const xml=new DOMParser().parseFromString(data,'application/xml');
      data=xml.getElementsByTagNameNS('*','return')[0]?.textContent;
    }
    data=JSON.parse(data);
  }
  const arr=leg==='ARR',side=arr?'origin':'destination';
  if(!data?.flights||typeof data.flights!=='object')throw Error('No flight data');
  return [].concat(data.flights).map(r=>{
    const t=parse(r.stad),code=r.airlineIata||'',n=String(r.flightNumber||'');
    if(r.flightLeg!==(arr?'ARRIVAL':'DEPARTURE')||!t||t<parse(w.from+" 00:00")||t>=parse(w.to+" 00:00")+day)throw Error('Invalid flight data');
    const p=r.path?.[side],route=p?.[side+'Iata']||'',city=p?.[side+'En']||'';
    const num=n.startsWith(code)?n:code+n,remark=(r.remark?.remarkEn||'').trim();
    const file=(r.airlineImage||'').replace(/^https?:\/\/mobileapp\.tavitlab\.com\/airlines(-new)?\//i,'');
    const logo=/^[a-z0-9_-]{1,48}\.(gif|png)$/i.test(file)?file.slice(0,-4):/^[a-z0-9]{2}$/i.test(code)?code:'';
    return {arr,t,est:parse(r.etad),actual:parse(r.atad),num,city,cityKa:p?.[side+"Ka"]||"",route,logo,code,remark,state:state(remark,arr),
      type:String(r.aircraftType||r.acType||''),reg:String(r.registration||r.tailNumber||''),
      seats:Number.isInteger(+r.seatCount)&&+r.seatCount>0&&+r.seatCount<=1000?+r.seatCount:null,
      airline:r.airlineName||'',gate:r.gate||'',checkin:r.checkin||'',carousel:r.carousel||'',
      key:leg+'|'+(r.afskey||[num,t,route].join('|'))};
  });
}
export async function flights(w,signal){
  async function request(leg){
    const soapData='<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:ser="http://services.ws.fi.tav.aero"><soapenv:Header/><soapenv:Body><ser:getList><code>TBS</code><flightType></flightType><flightLeg>'+leg+'</flightLeg><minStad>'+w.from+' 00:00</minStad><maxStad>'+w.to+' 23:59</maxStad><airlineIataCode></airlineIataCode><flightNumber></flightNumber></ser:getList></soapenv:Body></soapenv:Envelope>';
    const res=await fetch('https://flightinfo.tavtechnologies.aero/flights',{method:'POST',signal,redirect:'error',credentials:'omit',
      headers:{'Content-Type':'application/json',Authorization:'Token e0938c16afb1c3500843a29bab314d8b'},body:JSON.stringify({soapData})});
    if(!res.ok)throw Error('TAV HTTP '+res.status);
    return unpack(await res.json(),leg,w);
  }
  const rows=(await Promise.all(['ARR','DEP'].map(request))).flat();
  return [...new Map(rows.map(f=>[f.key,f])).values()].sort((a,b)=>a.t-b.t);
}

export function outlook(rows,w,now){
  const openings=[0,0,0],edges=new Map();
  const edge=(at,d)=>edges.set(at,(edges.get(at)||0)+d);
  for(const f of rows){
    if(f.actual||!included(f,w)||!open(f))continue;
    const eta=f.est||f.t,first=activity(f,w);
    const last=f.arr?eta+(w.arrival||30)*60000:Math.max(eta,f.t);
    if(!f.arr&&['time','delay','other'].includes(f.state)&&first>now&&first>=w.handling){
      for(let i=0;i<3;i++)if(first-now<=(i+1)*1800000)openings[i]++;
    }
    const a=Math.max(first,now,Math.min(w.handling,w.start)),b=Math.min(last,w.end);
    if(a<b){edge(a,1);edge(b,-1)}
  }
  let peak=0,start,end,prev,active=0;
  for(const [at,delta] of [...edges].sort(([a],[b])=>a-b)){
    if(active>peak){peak=active;start=prev;end=at}
    else if(active===peak&&active&&prev===end)end=at;
    active+=delta;prev=at;
  }
  return {openings,peak,start,end};
}
export function differences(old,f){
  if(!old)return [];
  const fields=[];
  if(old.gate!==f.gate)fields.push('Gate');
  if(old.t!==f.t||old.est!==f.est||old.actual!==f.actual)fields.push('Time');
  if(old.remark!==f.remark)fields.push('Status');
  return fields;
}

export function leadFor(f,w){
  if(!w.rules)return w.lead;
  return 60000*(w.rules['D:'+f.route.toUpperCase()]||w.rules['A:'+f.code.toUpperCase()]||w.defaultMin);
}
export function activity(f,w){return f.arr?f.est||f.t:f.t-leadFor(f,w)}
export function spans(f,w,a,b){
  const start=activity(f,w),end=f.arr?start+(w.arrival||30)*60000:Math.max(f.t,f.est||0);
  return open(f)&&!f.actual&&start<b&&end>a;
}
export function slots(rows,w,now){
  const result=[],half=1800000,begin=Math.max(now,Math.min(w.handling,w.start));
  for(let t=Math.floor(begin/half)*half;t<w.end;t+=half){
    const start=Math.max(begin,t),end=Math.min(w.end,t+half);
    result.push({start,end,rows:rows.filter(f=>spans(f,w,start,end))});
  }
  return result;
}
export function changeValue(value){
  if(typeof value==='number')return value;
  const text=String(value??'').trim();
  return /^[-–—]$/.test(text)?'':text;
}
export function changes(old,f){
  if(!old)return [];
  return [['gate','Gate'],['t','Scheduled'],['est','Estimated'],['actual','Actual'],['remark','Status']]
    .filter(([key])=>changeValue(old[key])!==changeValue(f[key])).map(([key,label])=>[label,old[key],f[key]]);
}
export function shouldAlert(fields,rule={},f){
  return fields.some(([k])=>{
    if(k==='Gate')return rule.gate!==false;
    if(k==='Status')return rule.status!==false;
    const actual=k==='Actual',n=actual?rule.actualDelay??rule.delay:rule.delay;
    return rule.time!==false&&(!n||((actual?f.actual:f.est)||f.t)-f.t>=n*60000);
  });
}
