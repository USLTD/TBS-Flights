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
  return date(t,true)+' '+clock(t)===m[0].slice(0,16)?t:null;
}
export function period(now,next,startMin=590,endMin=660,minutes=120){
  const lead=minutes*60000;
  const today=Math.floor((now+offset)/day)*day-offset;
  const change=today+startMin*60000,finish=today+endMin*60000;
  const morning=now<change&&now<finish,shift=next&&!morning?day:0;
  const start=morning&&!next?now:change+shift;
  const end=morning&&!next?finish:finish+day+shift;
  const from=date(start,true),to=date(end+lead-1,true);
  return {start,end,from,to,lead,key:from+'_'+to};
}
export function included(f,w){
  return f.arr?f.t>=w.start&&f.t<w.end:activity(f,w)<w.end&&Math.max(f.t,f.est||0)>w.start;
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
  if(s.endsWith('DELAYED'))return 'delay';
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
    const last=f.arr?eta+1800000:Math.max(eta,f.t);
    if(!f.arr&&['time','delay','other'].includes(f.state)&&first>now&&first>=w.start){
      for(let i=0;i<3;i++)if(first-now<=(i+1)*1800000)openings[i]++;
    }
    const a=Math.max(first,now,w.start),b=Math.min(last,w.end);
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
  const start=activity(f,w),end=f.arr?start+1800000:Math.max(f.t,f.est||0);
  return open(f)&&!f.actual&&start<b&&end>a;
}
export function slots(rows,w,now){
  const result=[],half=1800000,begin=Math.max(now,w.start);
  for(let t=Math.floor(begin/half)*half;t<w.end;t+=half){
    const start=Math.max(begin,t),end=Math.min(w.end,t+half);
    result.push({start,end,rows:rows.filter(f=>spans(f,w,start,end))});
  }
  return result;
}
export function changes(old,f){
  if(!old)return [];
  return [['gate','Gate'],['t','Scheduled'],['est','Estimated'],['actual','Actual'],['remark','Status']]
    .filter(([key])=>old[key]!==f[key]).map(([key,label])=>[label,old[key],f[key]]);
}
export function shouldAlert(fields,rule={},f){
  return fields.some(([k])=>k==='Gate'?rule.gate!==false:k==='Status'?rule.status!==false:
    rule.time!==false&&(!rule.delay||((f.actual||f.est||f.t)-f.t>=rule.delay*60000)));
}
