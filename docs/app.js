import {ka,tr} from './lang.js';
import {setup,offlineStatus} from './install.js';
import {paths} from './icons.js';
import {outlook,differences,period,flights,open,included,counts,stamp,clock,date} from './data.js';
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
const prefs={lead:120,density:"normal",black:false,groups:false,startMin:590,endMin:660,shift:0,direction:0,all:false,auto:true,summary:false,air:'',city:'',flight:'',...read('settings',{})};
let snapshots=read('schedules',[]),error='',busy=false,controller,shown=[],requested='',lastTry=0;
const range=(now,next)=>period(now,next,prefs.startMin,prefs.endMin,prefs.lead);
const windowNow=()=>range(Date.now(),prefs.shift===1);
const city=f=>ka&&f.cityKa?f.cityKa:f.city;
function cached(w,list=snapshots){
  const exact=list.find(s=>s.key===w.key);
  if(exact)return exact;
  // A previously fetched two-day response can cover the pre-shift morning.
  return list.find(s=>s.from<=w.start&&s.to>=w.end+w.lead);
}
const pins=new Set(read('pins',[])),folded=new Set();
let badge='',onlyPins=false,plan='';
const category={counter:'Counter open',boarding:'Boarding',call:'Last call',cancel:'cancel',done:'done',divert:'divert',closed:'Excluded'};
const hourKey=f=>stamp(f.t).slice(0,-2)+'00';
function forecast(rows,all,w){
  const {openings,peak,start,end}=outlook(rows,w,Date.now());
  const lines=[tr('Expected openings'),openings.map((v,i)=>(i+1)*30+' '+tr('min')+' · '+v).join('    '),'',
    tr('Peak overlap')+' · '+peak+' '+tr('flights'),peak?stamp(start)+' → '+stamp(end):'—',
    tr('Arrival window')+' · 30 '+tr('min'),tr('Check-in lead (min)')+' · '+prefs.lead,'',tr('Published schedule')];
  for(const arr of [true,false]){
    const list=all.filter(f=>f.arr===arr);
    lines.push(tr(arr?'ARR':'DEP')+' · '+(list.length?stamp(list[0].t)+' → '+stamp(list[list.length-1].t):'—'));
  }
  plan=lines.join(String.fromCharCode(10));
  $('outlook').textContent=tr('Outlook')+' · '+openings.join('/');
}
function summary(rows){
  function group(title,which,cls){
    const c=counts(which);
    return '<strong class="'+cls+'">'+(cls?icon(cls==='ARR'?'arrive':'depart'):'')+tr(title)+' '+(rows?c.remaining:'—')+'</strong>'+
      [['counter','Counter open'],['boarding','Boarding'],['call','Last call']].map(([k,label])=>cls?'<button data-status="'+cls+'-'+k+'" aria-pressed="'+(badge===cls+'-'+k)+'">'+pill(rows?'+'+c[k]:'—',glyph[k],k,tr(title)+' '+tr(label)+' '+(rows?c[k]:'—'))+'</button>':'<small>'+tr(k==='counter'?'Counter':label)+'</small>').join('');
  }
  const list=rows||[],c=counts(list);
  $('counts').innerHTML=group('Remaining',list,'')+(prefs.direction===2?'':group('ARR',list.filter(f=>f.arr),'ARR'))+(prefs.direction===1?'':group('DEP',list.filter(f=>!f.arr),'DEP'));
  $('metrics').innerHTML=['total','done','cancel','divert'].map(k=>pill((rows?c[k]:'—')+' '+tr(k),glyph[k]||'list',k)).join('');
}
function row(f,i){
  const left=Math.ceil(((f.est||f.t)-Date.now())/60000);
  const eta=open(f)&&!f.actual&&left>0?'<small>−'+left+' '+tr('min')+'</small>':'';
  const changes=f.changes?.length?'<small class="change">↻ '+f.changes.map(tr).join(' · ')+'</small>':'';
  return '<button class="flight" data-row="'+i+'"><span class="tile '+dir(f)+'">'+mark(f)+'<span>'+icon(f.arr?'arrive':'depart')+tr(dir(f))+'</span></span>'+
    '<span class="main"><b>'+(pins.has(f.key)?'★ ':'')+esc(f.num)+' <span class="'+dir(f)+'">'+esc(f.route)+'</span></b>'+status(f)+changes+'</span>'+
    '<span class="end">'+stamp(f.t)+eta+'<span class="meta">'+(f.est&&f.est!==f.t?pill(clock(f.est),'clock',f.est>f.t?'delay':''):'')+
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
  document.documentElement.dataset.density=prefs.density;
  document.documentElement.classList.toggle('black',prefs.black);
  forecast(rows||[],s?.rows||[],w);
  $('outlook').disabled=!s;
  if(!s)$('outlook').textContent=tr('Outlook');
  $('groups').setAttribute('aria-pressed',prefs.groups);
  $('stars').textContent='★ '+tr('Pinned');
  $('stars').setAttribute('aria-pressed',onlyPins);
  $('reset').hidden=!badge;
  if(badge)$('reset').textContent=tr(badge.split('-')[0])+' · '+tr(category[badge.split('-')[1]])+' ×';
  shown=prefs.summary&&!badge&&!onlyPins?[]:(rows||[]).filter(f=>badge?dir(f)+'-'+f.state===badge:onlyPins?pins.has(f.key):prefs.all||open(f));
  $('options').style.color=prefs.air||prefs.city||prefs.flight||prefs.summary?'#ffcf75':'';
  const buckets=new Map();
  if(prefs.groups)for(const f of shown)buckets.set(hourKey(f),(buckets.get(hourKey(f))||0)+1);
  $('board').innerHTML=shown.map((f,i)=>{
    if(!prefs.groups)return row(f,i);
    const h=hourKey(f),closed=folded.has(h);
    const title=i&&hourKey(shown[i-1])===h?'':'<button class="hour" data-hour="'+h+'" aria-expanded="'+!closed+'">'+(closed?'▸':'▾')+' '+h+' · '+buckets.get(h)+'</button>';
    return title+(closed?'':row(f,i));
  }).join('');
  $('notice').textContent=!s?(offline?tr('No saved schedule for this shift. Connect to load it.'):error?tr('Refresh failed')+' · '+error: tr('Loading flights…')):
    (stale?tr('Saved')+' '+stamp(s.at)+' · ':'')+(prefs.summary&&!badge&&!onlyPins?tr('Summary only'):shown.length?shown.length+' '+tr('flights'):tr('No matching flights'))+
    (error&&!offline?' · '+tr('Refresh failed'):'')+(writable?'':' · '+tr('Storage unavailable'));
}
function remember(w,rows){
  if(!rows.length&&cached(w)?.rows.length)throw Error('Empty schedule');
  const previous=new Map();
  for(const snap of snapshots)for(const f of snap.rows)if(!previous.has(f.key))previous.set(f.key,f);
  const alerts=[];
  for(const f of rows){
    const old=previous.get(f.key);
    f.changes=differences(old,f);
    if(f.changes.length&&pins.has(f.key)){
      const message=f.num+' · '+f.changes.map(tr).join(', ')+' · '+tr(f.remark||'Scheduled')+' · '+clock(f.est||f.t)+' · '+(f.gate||'—');
      alerts.push(message);
      if(window.Notification?.permission==='granted'&&navigator.serviceWorker){
        navigator.serviceWorker.ready.then(r=>r.showNotification('TBS Flights',{body:message,tag:f.key,icon:'./icon-192.png'})).catch(()=>{});
      }
    }
  }
  if(alerts.length)notify(alerts.join(String.fromCharCode(10)));
  const midnight=t=>Math.floor((t+14400000)/86400000)*86400000-14400000;
  const entry={key:w.key,at:Date.now(),from:midnight(w.start),to:midnight(w.end+w.lead-1)+86400000,rows};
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
  const state=category[f.state]||'Remaining';
  const count=(['counter','boarding','call'].includes(f.state)?tr('Separate')+' · ':'')+tr(state);
  d.querySelector('.settings').insertAdjacentHTML('beforeend',fact(tr('Counted as'),count)+
    (f.arr?fact(tr('Scheduled arrival'),stamp(f.t)):fact(tr('Passenger window'),stamp(f.t-windowNow().lead)+' → '+stamp(Math.max(f.t,f.est||0))))+
    '<button class="primary" id="pin"></button>');
  const pin=$('pin');
  const labelPin=()=>pin.textContent=(pins.has(f.key)?'★ '+tr('Unpin flight'):'☆ '+tr('Pin flight'));
  labelPin();
  pin.onclick=()=>{
    if(pins.has(f.key))pins.delete(f.key);
    else{
      pins.add(f.key);
      if(window.Notification?.permission==='default'){
        try{Promise.resolve(Notification.requestPermission()).then(p=>{if(p!=='granted')notify(tr('Alerts in app only'))}).catch(()=>notify(tr('Alerts in app only')))}
        catch{notify(tr('Alerts in app only'))}
      }else if(window.Notification?.permission!=='granted')notify(tr('Alerts in app only'));
    }
    save('pins',[...pins]);labelPin();render();
  };
  $('close').onclick=()=>d.close();
  $('logo').onclick=e=>e.currentTarget.setAttribute('aria-pressed',e.currentTarget.classList.toggle('zoom'));
  d.showModal();
}
function notify(message){$('alerts').textContent=message+' ×';$('alerts').hidden=false}
$('alerts').onclick=()=>$('alerts').hidden=true;
$('outlook').onclick=()=>{$('infoText').textContent=plan;$('info').showModal()};
$('groups').onclick=()=>{prefs.groups=!prefs.groups;folded.clear();change()};
$('stars').onclick=()=>{onlyPins=!onlyPins;badge='';folded.clear();render()};
$('reset').onclick=()=>{badge='';render()};
$('counts').onclick=e=>{
  const b=e.target.closest('[data-status]');
  if(!b)return;
  badge=badge===b.dataset.status?'':b.dataset.status;
  onlyPins=false;folded.clear();render();window.scrollTo(0,0);
};
$('board').onclick=e=>{
  const header=e.target.closest('[data-hour]');
  if(header){
    const h=header.dataset.hour;
    if(folded.has(h))folded.delete(h);else folded.add(h);
    render();return;
  }
  const b=e.target.closest('[data-row]');if(b)details(shown[b.dataset.row])};
function change(){save('settings',prefs);render()}
for(const k of ['shift','direction'])Array.from($(k).children).forEach((b,i)=>b.onclick=()=>{
  badge="";onlyPins=false;folded.clear();prefs[k]=i;change();if(k==='shift')refresh();
});
$('scope').onclick=()=>{onlyPins=false;badge="";prefs.all=!prefs.all;change()};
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
for(const k of ['auto','summary','air','city','flight','black']){
  const attr=typeof prefs[k]==='boolean'?'checked':'value';
  $(k)[attr]=prefs[k];$(k).oninput=()=>{prefs[k]=$(k)[attr];change()};
}
$('density').value=prefs.density;
$('density').onchange=()=>{
  prefs.density=$('density').value;
  change();
};
$('clear').onclick=()=>{badge='';onlyPins=false;for(const k of ['city','flight','air'])prefs[k]=$(k).value='';$('query').value='';change()};
$('lead').value=prefs.lead;
$('lead').onchange=()=>{
  if(!$('lead').checkValidity())return;
  prefs.lead=Number($('lead').value);change();offlineStatus();refresh();
};
let gesture;
document.addEventListener('touchstart',e=>{
  gesture=e.touches.length===1&&!e.target.closest('input,select,dialog')?{x:e.touches[0].clientX,y:e.touches[0].clientY,top:scrollY<=0}:null;
},{passive:true});
document.addEventListener('touchmove',e=>{
  if(!gesture)return;
  const t=e.touches[0],dy=t.clientY-gesture.y;
  $('pull').hidden=!(gesture.top&&dy>85&&dy>2*Math.abs(t.clientX-gesture.x));
},{passive:true});
document.addEventListener('touchcancel',()=>{gesture=null;$('pull').hidden=true});
document.addEventListener('touchend',e=>{
  if(!gesture)return;
  const t=e.changedTouches[0],dx=t.clientX-gesture.x,dy=t.clientY-gesture.y;
  if(Math.abs(dx)>70&&Math.abs(dx)>2*Math.abs(dy))$('direction').children[dx<0?2:1].click();
  else if(!busy&&gesture.top&&dy>85&&dy>2*Math.abs(dx))refresh();
  $('pull').hidden=true;gesture=null;
});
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
