import {ka,tr} from './lang.js';
import {setup,offlineStatus} from './install.js';
import {paths} from './icons.js';
import {period,flights,open,included,counts,stamp,clock,date} from './data.js';
const $=id=>document.getElementById(id);
const esc=s=>String(s).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const icon=name=>'<svg aria-hidden="true" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" stroke-linecap="round" fill="'+(name==='plane'?'currentColor':'none')+'">'+paths[name].map(d=>'<path d="'+d+'"/>').join('')+'</svg>';
document.querySelectorAll('[data-icon]').forEach(i=>i.outerHTML=icon(i.dataset.icon));
const pill=(label,ico,color,title='')=>'<span class="pill '+color+'" aria-label="'+esc(title||label)+'">'+icon(ico)+esc(label)+'</span>';
const glyph={closed:'gate_closed',counter:'counter',boarding:'boarding',call:'last_call',cancel:'cancel',divert:'divert',done:'check',gate:'go_gate',delay:'clock',time:'clock',other:'info'};
const status=f=>pill(tr(f.remark||(f.est>f.t?'Delayed':(f.est||f.t)<Date.now()?'Overdue':tr('Scheduled'))),glyph[f.state],f.state);
const dir=f=>f.arr?'ARR':'DEP';
const mark=f=>f.logo?'<img loading="lazy" referrerpolicy="no-referrer" alt="" src="https://mobileapp.tavitlab.com/airlines-new/'+esc(f.logo)+'.png">':icon('plane');
document.addEventListener('error',e=>{if(e.target instanceof HTMLImageElement)e.target.outerHTML=icon('plane')},true);
let writable=true;
function read(k,fallback){try{return JSON.parse(localStorage.getItem('tbs.v1.'+k))??fallback}catch{return fallback}}
function save(k,v){try{localStorage.setItem('tbs.v1.'+k,JSON.stringify(v))}catch{writable=false}}
const prefs={startMin:590,endMin:660,shift:0,direction:0,all:false,auto:true,summary:false,air:'',city:'',flight:'',...read('settings',{})};
let snapshots=read('schedules',[]),error='',busy=false,controller,shown=[],requested='',lastTry=0;
const range=(now,next)=>period(now,next,prefs.startMin,prefs.endMin);
const windowNow=()=>range(Date.now(),prefs.shift===1);
const city=f=>ka&&f.cityKa?f.cityKa:f.city;
function cached(w,list=snapshots){
  const exact=list.find(s=>s.key===w.key);
  if(exact)return exact;
  // A previously fetched two-day response can cover the pre-shift morning.
  return list.find(s=>s.from<=w.start&&s.to>=w.end+7200000);
}
function summary(rows){
  function group(title,which,cls){
    const c=counts(which);
    return '<strong class="'+cls+'">'+(cls?icon(cls==='ARR'?'arrive':'depart'):'')+tr(title)+' '+(rows?c.remaining:'—')+'</strong>'+
      [['counter','Counter open'],['boarding','Boarding'],['call','Last call']].map(([k,label])=>cls?pill(rows?'+'+c[k]:'—',glyph[k],k,tr(title)+' '+tr(label)+' '+(rows?c[k]:'—')):'<small>'+tr(k==='counter'?'Counter':label)+'</small>').join('');
  }
  const list=rows||[],c=counts(list);
  $('counts').innerHTML=group('Remaining',list,'')+(prefs.direction===2?'':group('ARR',list.filter(f=>f.arr),'ARR'))+(prefs.direction===1?'':group('DEP',list.filter(f=>!f.arr),'DEP'));
  $('metrics').innerHTML=['total','done','cancel','divert'].map(k=>pill((rows?c[k]:'—')+' '+tr(k),glyph[k]||'list',k)).join('');
}
function row(f,i){
  return '<button class="flight" data-row="'+i+'"><span class="tile '+dir(f)+'">'+mark(f)+'<span>'+icon(f.arr?'arrive':'depart')+tr(dir(f))+'</span></span>'+
    '<span class="main"><b>'+esc(f.num)+' <span class="'+dir(f)+'">'+esc(f.route)+'</span></b>'+status(f)+'</span>'+
    '<span class="end">'+stamp(f.t)+'<span class="meta">'+(f.est&&f.est!==f.t?pill(clock(f.est),'clock',f.est>f.t?'delay':''):'')+
    (f.gate?pill(f.gate,'gate','',tr('Gate')+' '+f.gate):'')+'</span></span></button>';
}
function render(){
  const w=windowNow(),s=cached(w),offline=!navigator.onLine;
  $('period').textContent=stamp(w.start)+' → '+stamp(w.end);
  $('sync').disabled=busy;
  const stale=offline||error||s&&Date.now()-s.at>300000;
  $('stamp').className=stale?'warn':'ok';
  $('stamp').textContent=(offline?tr('Offline'):busy?tr('Syncing'):error?tr('Retry'):stale?tr('Saved'):s?'✓':'')+(s?' '+clock(s.at):'');
  $('scope').textContent=prefs.all?tr('All flights'):tr('Open flights');
  $('scope').setAttribute('aria-pressed',prefs.all);
  for(const key of ['shift','direction'])Array.from($(key).children).forEach((b,i)=>b.setAttribute('aria-pressed',prefs[key]===i));
  const match=(v,q)=>v.toLowerCase().includes(q.toLowerCase().trim());
  const rows=s?.rows.filter(f=>included(f,w)&&(!prefs.direction||prefs.direction===(f.arr?1:2))&&
    match([f.num,f.route,f.airline,f.city,f.cityKa].join(' '),$('query').value)&&match(f.airline+' '+f.code,prefs.air)&&match(f.route+' '+f.city+' '+(f.cityKa||''),prefs.city)&&match(f.num,prefs.flight));
  summary(rows);
  shown=prefs.summary?[]:(rows||[]).filter(f=>prefs.all||open(f));
  $('options').style.color=prefs.air||prefs.city||prefs.flight||prefs.summary?'#ffcf75':'';
  $('board').innerHTML=shown.map(row).join('');
  $('notice').textContent=!s?(offline?tr('No saved schedule for this shift. Connect to load it.'):error?tr('Refresh failed')+' · '+error: tr('Loading flights…')):
    (stale?tr('Saved')+' '+stamp(s.at)+' · ':'')+(prefs.summary?tr('Summary only'):shown.length?shown.length+' '+tr('flights'):tr('No matching flights'))+
    (error&&!offline?' · '+tr('Refresh failed'):'')+(writable?'':' · '+tr('Storage unavailable'));
}
function remember(w,rows){
  if(!rows.length&&cached(w)?.rows.length)throw Error('Empty schedule');
  const midnight=t=>Math.floor((t+14400000)/86400000)*86400000-14400000;
  const entry={key:w.key,at:Date.now(),from:midnight(w.start),to:midnight(w.end+7200000-1)+86400000,rows};
  snapshots=[entry,...snapshots.filter(s=>s.key!==w.key)].slice(0,4);
  save('schedules',snapshots);
  offlineStatus();
}
async function refresh(){
  controller?.abort();
  const w=windowNow(),ac=new AbortController();
  requested=w.key;lastTry=Date.now();controller=ac;error='';busy=navigator.onLine;render();
  if(!busy)return;
  const timer=setTimeout(()=>ac.abort(),25000);
  try{
    const rows=await flights(w,ac.signal);
    if(controller!==ac)return;
    remember(w,rows);
  }catch(e){if(controller===ac)error=ac.signal.aborted?'Timed out':e.message}
  finally{clearTimeout(timer);if(controller===ac){busy=false;render()}}
}
function details(f){
  const airport=(code,city)=>'<div><b>'+esc(code||'—')+'</b><small>'+esc(city)+'</small></div>';
  const tbs=airport('TBS',tr('Tbilisi')),other=airport(f.route,city(f));
  const time=(label,t)=>'<div>'+label+'<b>'+clock(t)+'</b>'+(date(t)!==date(f.t)?date(t):'')+'</div>';
  const fact=(key,v)=>v?'<div class="line fact"><span>'+key+'</span><b>'+esc(v)+'</b></div>':'';
  const ref=f.actual||f.est,delta=ref?Math.trunc((ref-f.t)/60000):0;
  const d=$('details');
  d.innerHTML='<div class="hero"><div class="brand"><button id="logo" aria-label="'+tr("Expand airline logo")+'">'+mark(f)+'</button><div><strong>'+esc(f.num)+'</strong><br><small>'+esc(f.airline)+'</small></div><button id="close" aria-label="'+tr("Close")+'">'+icon('close')+'</button></div>'+
    '<div class="route">'+(f.arr?other:tbs)+'<span></span>'+icon('plane')+'<span></span>'+(f.arr?tbs:other)+'</div></div>'+
    '<div class="settings"><div class="line"><b>'+date(f.t)+(f.arr?' · '+tr('Arrival'):' · '+tr('Departure'))+'</b>'+status(f)+'</div>'+
    '<div class="times">'+time(tr('Scheduled'),f.t)+(ref?time(f.actual?tr('Actual'):tr('Estimated'),ref):'')+'</div>'+
    (delta?'<div class="line fact">'+tr("Difference")+pill((delta>0?'+':'')+delta+' '+tr('min'),'clock',delta>0?'delay':'done')+'</div>':'')+
    (f.actual&&f.est&&f.est!==f.actual?fact(tr('Estimated'),stamp(f.est)):'')+fact(tr('Gate'),f.gate)+fact(tr('Check-in'),f.checkin)+fact(tr('Carousel'),f.carousel)+'</div>';
  $('close').onclick=()=>d.close();
  $('logo').onclick=e=>e.currentTarget.setAttribute('aria-pressed',e.currentTarget.classList.toggle('zoom'));
  d.showModal();
}
$('board').onclick=e=>{const b=e.target.closest('[data-row]');if(b)details(shown[b.dataset.row])};
function change(){save('settings',prefs);render()}
for(const k of ['shift','direction'])Array.from($(k).children).forEach((b,i)=>b.onclick=()=>{
  prefs[k]=i;change();if(k==='shift')refresh();
});
$('scope').onclick=()=>{prefs.all=!prefs.all;change()};
$('sync').onclick=refresh;
$('query').oninput=render;
$('stamp').onclick=()=>{
  const s=cached(windowNow());
  $('infoText').textContent=(s?tr('Last sync')+' '+stamp(s.at)+' · '+tr('Tbilisi time')+'. ':tr('No saved data.')+' ')+(error||'')+(navigator.onLine?'':' '+tr('Offline')+'.');
  $('info').showModal();
};
$('language').value=ka?'ka':'en';
$('language').onchange=()=>{
  try{localStorage.setItem('tbs.language',$('language').value);location.reload()}
  catch{$('notice').textContent=tr('Storage unavailable')}
};
for(const k of ['startMin','endMin']){
  const input=$(k);
  input.value=new Date(prefs[k]*60000).toISOString().slice(11,16);
  input.onchange=()=>{
    if(!input.validity.valid)return;
    const [h,m]=input.value.split(':').map(Number);
    prefs[k]=60*h+m;
    change();offlineStatus();refresh();
  };
}
$('options').onclick=()=>$('prefs').showModal();
for(const k of ['auto','summary','air','city','flight']){
  const attr=typeof prefs[k]==='boolean'?'checked':'value';
  $(k)[attr]=prefs[k];$(k).oninput=()=>{prefs[k]=$(k)[attr];change()};
}
$('clear').onclick=()=>{for(const k of ['city','flight','air'])prefs[k]=$(k).value='';$('query').value='';change()};
setup(()=>{
  const saved=read('schedules',[]);
  return [false,true].map(next=>{
    const w=range(Date.now(),next),s=cached(w,saved);
    return s?.rows.some(f=>included(f,w))?stamp(s.at):null;
  });
},async()=>{
  const now=Date.now();
  const results=await Promise.allSettled([false,true].map(async next=>{
    const w=range(now,next),ac=new AbortController(),timer=setTimeout(()=>ac.abort(),25000);
    try{
      const rows=await flights(w,ac.signal);
      if(!rows.some(f=>included(f,w)))throw Error('No published flights');
      remember(w,rows);
    }finally{clearTimeout(timer)}
  }));
  if(results[prefs.shift].status==='fulfilled')error='';
  render();
  return writable&&results.every(r=>r.status==='fulfilled');
});
function tick(){
  if(document.hidden)return;
  if(windowNow().key!==requested||(!busy&&prefs.auto&&Date.now()-lastTry>=120000))refresh();
  else render();
}
addEventListener('online',refresh);
addEventListener('offline',()=>{controller?.abort();render()});
document.addEventListener('visibilitychange',tick);
setInterval(tick,30000);
refresh();
