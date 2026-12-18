import {date,clock,stamp,activity,counts,DAY,fromISO} from './data.js';
import {tr} from './lang.js';

const regions={};
for(const group of 'GE TBS BUS KUT|TR IST SAW AYT ESB ADB BJV DLM GZP TZX ADA COV|AE SHJ DXB DWC AUH RKT FJR|AZ GYD GNJ|AM EVN LWN|RU VKO SVO DME ZIA LED AER KRR MRV KZN UFA SVX OVB KUF ROV GOJ PEE CEK MCX IKT VOG ASF GRV KGD TJM OMS|KZ ALA NQZ TSE SCO GUW CIT AKX KGF|UZ TAS SKD BHK FEG UGC NMA|TM ASB|TJ DYU|KG FRU BSZ OSS|SA RUH DMM JED MED ELQ AHB|KW KWI|BH BAH|QA DOH|OM MCT SLL|IL TLV HFA ETM|JO AMM AQJ|LB BEY|IR IKA THR MHD IFN TBZ SYZ|IQ BGW EBL BSR NJF ISU|IN DEL BOM GOI GOX BLR HYD|PK ISB LHE KHI|CN URC PEK PKX PVG CAN SZX XIY CTU TFU HGH|HK HKG|KR ICN|JP NRT HND|TH BKK HKT|EG CAI SSH HRG HBE SPX|ET ADD|MA CMN|TN MIR NBE TUN|CY LCA PFO|GR ATH SKG HER RHO|IT FCO CIA MXP BGY VCE BLQ NAP BRI|DE MUC FRA BER DUS CGN STR HAM FMM DTM HHN NUE LEJ|PL WAW WMI KRK WRO KTW GDN|GB LHR LGW STN LTN MAN EDI|FR CDG ORY BVA NCE LYS MRS|NL AMS EIN|BE BRU CRL|AT VIE SZG|CH ZRH GVA BSL|CZ PRG|SK BTS|HU BUD|RS BEG|ME TIV TGD|HR ZAG SPU|ES MAD BCN VLC AGP|PT LIS OPO|LV RIX|LT VNO KUN|EE TLL|BY MSQ|UA KBP IEV ODS LWO|MD RMO KIV|RO OTP|BG SOF VAR BOJ|DK CPH|SE ARN|FI HEL|NO OSL|AL TIA|MK SKP OHD|SI LJU|MT MLA|IE DUB|US JFK EWR IAD ORD|MV MLE|LK CMB|BD DAC'.split('|')){
  const [cc,...codes]=group.split(' ');
  for(const code of codes)regions[code]=cc;
}
export function flag(code){
  const cc=regions[code];
  return cc?.length===2?String.fromCodePoint(...[...cc].map(ch=>127397+ch.charCodeAt(0))):'';
}
export function quiet(p,now){
  const [h,m]=clock(now).split(':').map(Number),t=h*60+m;
  return p.muteFrom!==p.muteTo&&(p.muteFrom<p.muteTo?t>=p.muteFrom&&t<p.muteTo:t>=p.muteFrom||t<p.muteTo);
}
export const limits={startMin:[0,1439],lastMin:[0,1439],lead:[15,360],arrival:[1,240],
  refreshMin:[1,60],muteFrom:[0,1439],muteTo:[0,1439],retention:[0,3650],load:[1,100]};
const toggles=['auto','showGate','showCheck','showBags','showEta','black','groups','activitySort','summary','showChanges'];
export function config(p,roster,rules){
  const settings={};
  for(const k of Object.keys(limits))settings[k]=p[k];
  for(const k of toggles)settings[k]=(k==='activitySort'||k==='showChanges')?p[k]!==false:!!p[k];
  settings.density=p.density;
  return {format:'tbs.settings.v1',settings,roster,rules};
}
export function validate(obj){
  const {format,settings:s,roster:p,rules}=obj;
  function check(ok){if(!ok)throw Error('Invalid settings file')}
  check(format==='tbs.settings.v1'&&s&&p&&rules&&typeof rules==='object'&&!Array.isArray(rules));
  for(const [k,[min,max]] of Object.entries(limits))check(Number.isInteger(s[k])&&s[k]>=min&&s[k]<=max);
  check(['normal','compact','comfortable'].includes(s.density)&&toggles.every(k=>typeof s[k]==='boolean'||(k==='showChanges'&&!Object.hasOwn(s,k))));
  for(const k of ['sector','mine','away'])check(Number.isInteger(p[k])&&p[k]>=(k==='away'?0:1)&&p[k]<=4);
  for(const k of ['anchor','first','last'])check(typeof p[k]==='string'&&
    ((k!=='anchor'&&!p.away&&!p[k])||/^20\d\d-\d\d-\d\d$/.test(p[k])&&fromISO(p[k])));
  check(!p.away||p.first>p.anchor&&p.last>=p.first);
  for(const [key,n] of Object.entries(rules))check(/^(D:[A-Z]{3}|A:[A-Z0-9]{2})$/.test(key)&&Number.isInteger(n)&&n>=15&&n<=360);
  const clean={};for(const k of ['sector','mine','away','anchor','first','last'])clean[k]=p[k];
  return config(s,clean,rules);
}
const full=t=>t?date(t,true)+' '+clock(t):'';
export function report(rows,w,p,notes,label){
  const c=counts(rows),edges=new Map();
  let seats=0,known=0,peak=0,at=0,active=0;
  const edge=(t,n)=>edges.set(t,(edges.get(t)||0)+n);
  const grid=[['Flight','Direction','Route','Scheduled','Estimated','Actual','Activity time','Status','Gate','Check-in','Carousel','Aircraft type','Registration','Seats'].map(tr)];
  for(const f of rows){
    const v=notes[f.key]||{},n=v.seats||f.seats||0;
    const when=activity(f,w),eta=f.actual||f.est||f.t;
    grid.push([f.num,tr(f.arr?'Arrival':'Departure'),f.arr?f.route+' → TBS':'TBS → '+f.route,full(f.t),full(f.est),full(f.actual),full(when),
      tr(f.remark||'Scheduled'),f.gate,f.checkin,f.carousel,v.type||f.type||'',v.reg||f.reg||'',n||'']);
    if(['cancel','divert'].includes(f.state))continue;
    if(n>0){known++;seats+=n}
    const a=Math.max(f.arr?eta:when,Math.min(w.start,w.handling));
    const b=Math.min(w.end,f.arr?eta+p.arrival*60000:Math.max(eta,f.t));
    if(a<b){edge(a,1);edge(b,-1)}
  }
  for(const [t,n] of [...edges].sort(([a],[b])=>a-b)){
    active+=n;if(active>peak){peak=active;at=t}
  }
  const lines=[label,full(w.start)+' → '+full(w.end),
    tr('Remaining')+' '+c.remaining+' · '+tr('Counted')+' '+c.total,
    tr('Check-in open')+' +'+c.counter+' · '+tr('Boarding')+' +'+c.boarding+' · '+tr('Last call')+' +'+c.call,
    tr('Completed')+' '+c.done+' · '+tr('Cancelled')+' '+c.cancel+' · '+tr('Diverted')+' '+c.divert,
    tr('Projected peak')+' '+peak+(at?' · '+stamp(at):''),
    tr('Flights with seat data')+' '+known+'/'+(rows.length-c.cancel-c.divert),
    tr('Estimated passengers')+' · '+(known?Math.round(seats*p.load/100)+' ('+p.load+'%)':'—')];
  return {grid,lines,peak,at,remaining:c.remaining,total:c.total};
}
export function download(name,type,body){
  const url=URL.createObjectURL(new Blob([body],{type}));
  const a=document.createElement('a');a.href=url;a.download=name;document.body.append(a);a.click();a.remove();
  setTimeout(()=>URL.revokeObjectURL(url),60000);
}
export function spreadsheet(grid,excel){
  const xml=s=>String(s).replace(/[\x00-\x08\x0B\x0C\x0E-\x1F]/g,'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;');
  const csv=s=>'"'+(/^\s*[=+@-]/.test(s)?"'":'')+String(s).replaceAll('"','""')+'"';
  if(!excel)return '\uFEFF'+grid.map(row=>row.map(csv).join(',')).join('\r\n');
  return '<?xml version="1.0" encoding="UTF-8"?><?mso-application progid="Excel.Sheet"?>'+
    '<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet"><Worksheet ss:Name="TBS"><Table>'+
    grid.map(row=>'<Row>'+row.map(s=>'<Cell><Data ss:Type="String">'+xml(s)+'</Data></Cell>').join('')+'</Row>').join('')+'</Table></Worksheet></Workbook>';
}
