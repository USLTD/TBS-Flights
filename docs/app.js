import {flag,quiet,report,download,spreadsheet,config,validate} from './duty.js';
import {ka,tr,duration,countdown} from './lang.js';
import {setup,offlineStatus} from './install.js';
import {paths} from './icons.js';
import {dutyDate,sectorAt,nextDuty,exchange,iso,fromISO,DAY,outlook,activity,spans,slots,changeValue,changes,shouldAlert,period,flights,open,included,counts,stamp,clock,date} from './data.js';
const $=id=>document.getElementById(id);
const esc=s=>String(s).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const icon=name=>'<svg aria-hidden="true" viewBox="0 0 24 24" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" stroke-linecap="round" fill="'+(name==='plane'?'currentColor':'none')+'">'+paths[name].map(d=>'<path d="'+d+'"/>').join('')+'</svg>';
document.querySelectorAll('[data-icon]').forEach(i=>i.outerHTML=icon(i.dataset.icon));
const pill=(label,ico,color,title='')=>'<span class="pill '+color+'" aria-label="'+esc(title||label)+'">'+icon(ico)+esc(label)+'</span>';
const glyph={closed:'gate_closed',counter:'counter',boarding:'boarding',call:'last_call',cancel:'cancel',divert:'divert',done:'check',gate:'go_gate',delay:'clock',time:'clock',other:'info'};
const staleData=(s,now=Date.now())=>!navigator.onLine||!!error||!s||now-s.at>300000;
function status(f,stale){
  const past=open(f)&&!f.actual&&(f.est||f.t)+60000<=Date.now();
  const label=tr(f.remark||(past?'Overdue':f.est>f.t?'Delayed':'Scheduled'));
  const saved=f.remark&&open(f)&&(stale||past);
  return pill((saved?tr('Saved')+' · ':'')+label,glyph[f.state],saved?'saved-status':f.state);
}
const localTime=(t,reference)=>iso(t)===iso(reference)?clock(t):stamp(t);
const dayLabel=t=>iso(t)===iso(Date.now())?tr('Today'):iso(t)===iso(Date.now()+DAY)?tr('Tomorrow'):iso(t)===iso(Date.now()-DAY)?tr('Yesterday'):'';
const dir=f=>f.arr?'ARR':'DEP';
// Keep a visible fallback throughout a slow load, a failed logo or a cold offline start.
const mark=f=>'<span class="airline-mark">'+icon('plane')+(f.logo?'<img loading="lazy" referrerpolicy="no-referrer" alt="" src="https://mobileapp.tavitlab.com/airlines-new/'+esc(f.logo)+'.png">':'')+'</span>';
document.addEventListener('load',e=>{
  if(e.target instanceof HTMLImageElement&&e.target.closest('.airline-mark')){
    e.target.parentElement.classList.add('loaded');
    if(e.target.closest('#logo'))$('logo').disabled=false;
  }
},true);
document.addEventListener('error',e=>{
  if(e.target instanceof HTMLImageElement&&e.target.closest('.airline-mark'))e.target.remove();
},true);
let writable=true;
function read(k,fallback){try{return JSON.parse(localStorage.getItem('tbs.v1.'+k))??fallback}catch{return fallback}}
function save(k,v){try{localStorage.setItem('tbs.v1.'+k,JSON.stringify(v))}catch{writable=false}}
const prefs={showGate:true,showEta:true,showChanges:true,showCheck:false,showBags:false,lead:120,density:"normal",black:false,groups:false,arrival:30,muteFrom:0,muteTo:0,refreshMin:2,retention:0,tone:0,load:80,startMin:590,lastMin:590,shift:0,direction:0,all:false,auto:true,summary:false,air:'',city:'',flight:'',...read('settings',{})};
let snapshots=read('schedules',[]),error='',busy=false,controller,shown=[],requested='',lastTry=0;
const journal=read('journal',[]),rules=read('leads',{}),alertsFor=read('alerts',{}),saved=read('filters',[]);
let displayedFlight=null;
let handover=false,shared=false,preset=null,bar=null,bars=[],activitySort=prefs.activitySort!==false;
const orderTime=f=>activitySort?activity(f,{rules,defaultMin:prefs.lead}):f.t;
const heading=t=>[dayLabel(t),date(t,iso(t).slice(0,4)!==iso(Date.now()).slice(0,4))].filter(Boolean).join(' · ');
// An incoming selection becomes the on-duty view at exchange. A calendar
// selection stays on the requested date even when that date has passed.
const rota=read('roster',{anchor:'2026-12-17',sector:1,mine:4,away:0,first:'',last:''});
let calendarDate=null;
const dutyName=d=>tr('Sector')+' '+sectorAt(d,rota);
const dutyLabel=d=>dutyName(d)+' · '+stamp(d+exchange);
function range(now,next,fixed=null){
  const w=period(now,next,prefs.startMin,prefs.lastMin,Math.max(prefs.lead,...Object.values(rules)),fixed);
  return {...w,rules,defaultMin:prefs.lead,arrival:prefs.arrival};
}
function windowNow(){
  const now=Date.now(),current=dutyDate(now);
  if(prefs.shift===1&&prefs.incoming!==current+DAY){prefs.shift=0;save('settings',prefs)}
  const selected=calendarDate??(current+prefs.shift*DAY);
  if(!handover)return range(now,false,selected);
  const d=calendarDate??current;
  const one=range(now,false,d),two=range(now,true,d+DAY);
  return {...one,one,two,end:two.end,lastOpening:two.lastOpening,key:one.key+'+'+two.key};
}
function navigate(date){
  calendarDate=date;shared=false;bar=null;folded.clear();
  handover=false;scrollTo(0,0);refresh();
}
// Keep the platform date picker and ISO value. The board displays day first
// even when the device locale would render a US month-first input.
function dateField(id,label,value){
  return '<label>'+tr(label)+'<span class="calendar-value"><span aria-hidden="true">'+icon('calendar')+'<b></b></span>'+
    '<input type="date" id="'+id+'" min="2000-01-01" max="2099-12-31" required value="'+esc(value)+'"></span></label>';
}
function bindDate(id){
  const field=$(id);
  const update=()=>field.previousElementSibling.querySelector('b').textContent=
    field.value?field.value.split('-').reverse().join('/'):'—';
  field.addEventListener('keydown',e=>{
    if(/^(Arrow|[0-9]|Backspace|Delete)/.test(e.key))field.classList.add('editing');
  });
  for(const type of ['blur','pointerdown'])field.addEventListener(type,()=>field.classList.remove('editing'));
  field.addEventListener('input',update);
  field.addEventListener('change',update);
  update();
}
function calendar(){
  const today=dutyDate(Date.now()),mine=nextDuty(today,rota);
  panel(tr('Duty calendar'),'<p>'+tr('On duty changes at 10:00. Incoming is the sector taking over at the next 10:00.')+'</p>'+
    '<b>'+dutyLabel(windowNow().d)+'</b><p>'+tr('Last opening (inclusive)')+' · '+stamp(windowNow().lastOpening-60000)+'</p>'+
    button('prev','Previous duty')+'<button id="mine">'+tr('My next duty')+' · '+dutyLabel(mine)+'</button>'+
    dateField('chosen','Duty start date',iso(windowNow().d))+
    '<b id="preview"></b>'+button('go','Show date')+button('config','Sector rotation'));
  bindDate('chosen');
  $('prev').onclick=()=>{extra.close();navigate(windowNow().d-DAY)};
  $('mine').onclick=()=>{extra.close();navigate(mine)};
  $('chosen').oninput=()=>{$('preview').textContent=$('chosen').validity.valid?dutyLabel(fromISO($('chosen').value)):''};
  $('chosen').oninput();
  $('go').onclick=()=>{if($('chosen').reportValidity()){extra.close();navigate(fromISO($('chosen').value))}};
  $('config').onclick=editRota;
}
function editRota(){
  const select=(id,name,start=1)=>'<label>'+tr(name)+'<select id="'+id+'">'+[0,1,2,3,4].slice(start).map(i=>
    '<option value="'+i+'" '+(rota[id]===i?'selected':'')+'>'+(i?tr('Sector')+' '+i:tr('None'))+'</option>').join('')+'</select></label>';
  const day=(id,name)=>dateField(id,name,rota[id]);
  panel(tr('Sector rotation'),select('mine','My sector')+day('anchor','Known duty date')+select('sector','Sector starting that day')+
    '<h3>'+tr('Temporary reassignment')+'</h3>'+select('away','Sector away',0)+
    '<div id="temporary">'+day('first','First day away')+day('last','Last day away')+'<p>'+tr('The sector returns to rotation after the last day.')+'</p></div>'+
    '<p id="invalid" role="alert"></p>'+button('apply','Save'));
  for(const id of ['anchor','first','last'])bindDate(id);
  $('away').onchange=()=>$('temporary').hidden=!+$('away').value;
  $('away').onchange();
  $('apply').onclick=()=>{
    const r={};for(const k of ['mine','sector','away'])r[k]=+$(k).value;
    for(const k of ['anchor','first','last'])r[k]=$(k).value;
    if(!$('anchor').reportValidity()||r.away&&(!$('first').reportValidity()||!$('last').reportValidity()))return;
    if(r.away&&(r.first<=r.anchor||r.last<r.first)){$('invalid').textContent=tr('Choose dates after the known duty, in order.');return}
    Object.assign(rota,r);save('roster',rota);extra.close();render();
  };
}
$('calendar').onclick=calendar;
$('roster').onclick=editRota;
$('metrics').onclick=()=>panel(tr('Count details'),'<p>'+tr('Counted includes remaining, completed, cancelled and diverted flights. Check-in open, boarding and last call are separate. Gate closed is excluded.')+'</p><p>'+tr('Active includes remaining flights and the three separate groups.')+'</p>');
const notes=read('annotations',{}),reports=read('reports',[]);
function trimHistory(){
  if(!prefs.retention)return;
  const before=Date.now()-prefs.retention*DAY;
  for(let i=journal.length-1;i>=0;i--)if(journal[i].read&&journal[i].at<before)journal.splice(i,1);
  save('journal',journal);
}
function annotate(f){
  const v=notes[f.key]||{};
  const edit=(key,title,placeholder)=>'<label>'+tr(title)+'<input type="text" maxlength="32" id="'+key+'" placeholder="'+esc(placeholder||'')+'" value="'+esc(v[key]||'')+'"></label>';
  panel(f.num+' · '+tr('Notes and aircraft'),'<label>'+tr('Flight notes')+'</label><textarea id="note" rows="4" maxlength="1600">'+esc(v.note||'')+'</textarea>'+
    edit('type','Aircraft type',f.type)+edit('reg','Registration',f.reg)+
    '<label>'+tr('Seats')+'<input id="seats" type="number" min="1" max="1000" placeholder="'+esc(f.seats||'')+'" value="'+(v.seats||'')+'"></label>'+
    '<p>'+tr('Local entries override available aircraft data. Leave blank to reset.')+'</p>'+button('annotate','Save'));
  $('annotate').onclick=()=>{
    if(!$('seats').reportValidity())return;
    const n={note:$('note').value.trim(),type:$('type').value.trim(),reg:$('reg').value.trim(),seats:+$('seats').value};
    if(Object.values(n).some(Boolean))notes[f.key]=n;else delete notes[f.key];
    save('annotations',notes);extra.close();$('details').close();details(f);render();
  };
}
function dutyRows(w,s){return s.rows.filter(f=>included(f,w))}
function rememberReport(w,s){
  const rows=dutyRows(w,s);
  if(!rows.length||w.one)return;
  const result=report(rows,w,prefs,notes,dutyName(w.d));
  const item={day:w.d,seen:s.at,peak:result.peak,at:result.at,total:result.total,remaining:result.remaining};
  const i=reports.findIndex(v=>v.day===w.d);
  if(i>=0&&reports[i].seen>s.at)return;
  if(i>=0)reports.splice(i,1);
  reports.unshift(item);reports.length=Math.min(reports.length,120);save('reports',reports);
}
function reportView(){
  const w=windowNow(),s=cached(w);
  const rows=s?dutyRows(w,s):[];
  const label=dutyName(w.d)+(w.two?' → '+dutyName(w.two.d):'');
  const {grid,lines}=report(rows,w,prefs,notes,label);
  const name='TBS-'+iso(w.d)+(w.two?'-2':'');
  const handoverRows=rows.filter(f=>open(f)&&included(f,w.two||range(Date.now(),true,w.d+DAY))&&(!w.one||included(f,w.one)));
  lines.push(tr('Shared active flights')+' · '+handoverRows.length);
  lines.push(...handoverRows.map(f=>f.num+' · '+f.route+' · '+clock(f.t)+' · '+tr(f.remark||'Scheduled')));
  if(s)lines.push(tr('Last observation')+' · '+stamp(s.at));
  panel(tr('Handover report'),(rows.length?'<p>'+tr('Report includes the whole duty, regardless of filters.')+'</p><div class="summaryText">'+esc(lines.join('\n'))+'</div>'+
    '<div class="actions">'+button('csv','CSV')+button('excel','Excel XML')+button('pdf','Print / PDF')+'</div>':tr('Data unavailable'))+
    '<h3>'+tr('Saved reports')+'</h3>'+ (reports.map((v,i)=>'<button data-history="'+i+'">'+esc(dutyName(v.day))+' · '+date(v.day,true)+' · '+tr('Counted')+' '+v.total+'<br>'+tr('Projected peak')+' '+v.peak+(v.at?' · '+stamp(v.at):'')+' · '+tr('Last observation')+' '+stamp(v.seen)+'</button>').join('')||tr('No saved reports')));
  body.querySelectorAll('[data-history]').forEach(b=>b.onclick=()=>{extra.close();navigate(reports[b.dataset.history].day)});
  if(!rows.length)return;
  $('csv').onclick=()=>download(name+'.csv','text/csv;charset=utf-8',spreadsheet(grid,false));
  $('excel').onclick=()=>download(name+'.xml','application/vnd.ms-excel',spreadsheet(grid,true));
  $('pdf').onclick=()=>{
    const page=$('paper');
    page.innerHTML='<h2>TBS · '+tr('Handover report')+'</h2><p class="summaryText">'+esc(lines.join('\n'))+'</p><table>'+
      grid.map(row=>'<tr>'+row.map(cell=>'<td>'+esc(cell)+'</td>').join('')+'</tr>').join('')+'</table>';
    extra.close();window.print();
  };
}
$('reports').onclick=reportView;
$('settingsOut').onclick=()=>download('TBS-settings.json','application/json',JSON.stringify(config(prefs,rota,rules),null,2));
$('settingsIn').onclick=()=>$('file').click();
$('file').onchange=async()=>{
  const file=$('file').files[0];$('file').value='';if(!file)return;
  try{
    if(file.size>65536)throw Error();
    const data=validate(JSON.parse(await file.text()));
    if(!confirm(tr('Replace board and rotation settings on this device?')))return;
    save('settings',{...prefs,...data.settings});save('roster',data.roster);save('leads',data.rules);
    if(!writable)throw Error();
    location.reload();
  }catch{alert(tr('Invalid settings file'))}
};
$('clearLog').onclick=()=>{
  if(confirm(tr('Delete all changes on this device, including unread changes?'))){
    journal.length=0;save('journal',journal);render();
  }
};
for(const key of ['arrival','refreshMin','load','retention']){
  const el=$(key);el.value=prefs[key];el.onchange=()=>{
    if(!el.reportValidity())return;
    prefs[key]=+el.value;change();if(key==='retention'){trimHistory();render()}
  };
}
let soundContext;
function chime(){
  if(!prefs.tone||quiet(prefs,Date.now()))return;
  try{
    const c=soundContext??=new AudioContext();c.resume().catch(()=>{});
    const tone=c.createOscillator(),gain=c.createGain();
    tone.type='sine';tone.frequency.value=prefs.tone;
    gain.gain.setValueAtTime(.09,c.currentTime);gain.gain.exponentialRampToValueAtTime(.001,c.currentTime+.32);
    tone.connect(gain);gain.connect(c.destination);tone.start();tone.stop(c.currentTime+.33);
  }catch{}
}
$('tone').value=prefs.tone;
$('tone').onchange=()=>{prefs.tone=+$('tone').value;change();chime()};
trimHistory();

function combine(w){
  const a=cached(w.one),b=cached(w.two);
  if(!a||!b)return;
  const unique=new Map();
  for(const snap of [a,b].sort((x,y)=>x.at-y.at))for(const f of snap.rows)unique.set(f.key,f);
  return {at:Math.min(a.at,b.at),rows:[...unique.values()].sort((x,y)=>x.t-y.t)};
}
function desc(fields){
  return fields.map(([label,from,to])=>{
    const a=changeValue(from),b=changeValue(to);
    if(a===b)return '';
    const format=v=>typeof v==='number'?(a&&b&&iso(a)===iso(b)?clock(v):stamp(v)):tr(v);
    if(!a)return tr(label==='Gate'?'Gate assigned':label)+' · '+format(b);
    return tr(label)+' '+format(a)+' → '+(b?format(b):tr('Not listed'));
  }).filter(Boolean).join(' · ');
}
function changeNotice(fields){
  const message=desc(fields);
  if(!message)return '';
  // Retain the arrow as text for copying and screen readers.
  const arrow='<span class="transition"><span>→</span>'+icon('transition')+'</span>';
  // Wrap each arrow with the first word of its new value, even in long status lists.
  const body=esc(message).replace(/ → (\S+)/g,' <span class="change-value">'+arrow+' $1</span>');
  return '<small class="change">'+icon('refresh')+'<span>'+body+'</span></small>';
}
const extra=$('extra'),body=extra.querySelector('.settings');
function panel(title,html){
  extra.querySelector('h2').textContent=title;body.innerHTML=html;
  extra.querySelector('.bar button').onclick=()=>extra.close();
  if(!extra.open)extra.showModal();
  extra.scrollTop=0;
}
const button=(id,name)=>'<button id="'+id+'">'+tr(name)+'</button>';
const check=(id,label,on)=>'<label>'+tr(label)+'<input type="checkbox" id="'+id+'" '+(on?'checked':'')+'></label>';
const field=(id,label,value)=>'<label>'+tr(label)+'<input type="number" min="0" max="1440" id="'+id+'" value="'+Number(value||0)+'"></label>';
function history(key,all=!!key){
  const events=journal.filter(e=>(!key||e.key===key)&&(all||!e.read));
  panel(tr(key?'History':'Changes'),(key?'':button('toggleLog',all?'Unread':'History'))+(events.some(e=>!e.read)?button('mark','Mark all read'):'')+
    (events.map((e,i)=>'<section class="event"><b>'+esc(e.num)+' · '+tr(e.key.startsWith('ARR|')?'Arrival':'Departure')+' · '+stamp(e.at)+'</b><div>'+esc(desc(e.fields))+'</div>'+
      (e.read?'':'<button data-read="'+i+'">'+tr('Mark read')+'</button>')+'</section>').join('')||tr('No changes')));
  if($('toggleLog'))$('toggleLog').onclick=()=>history(key,!all);
  const mark=list=>{list.forEach(e=>e.read=true);save('journal',journal);history(key,all);render()};
  if($('mark'))$('mark').onclick=()=>mark(events);
  body.querySelectorAll('[data-read]').forEach(b=>b.onclick=()=>mark([events[b.dataset.read]]));
}
function alertOptions(f){
  const r=alertsFor[f.key]||{};
  panel(f.num+' · '+tr('Alerts'),'<div class="permission" role="status"></div>'+check('ag','Gate',r.gate!==false)+check('as','Status',r.status!==false)+
    check('at','Time',r.time!==false)+field('delay','Minimum estimate delay (min)',r.delay)+field('actualDelay','Minimum actual delay (min)',r.actualDelay??r.delay)+'<small>'+tr('0 for any time change')+'</small>'+button('apply','Save'));
  permissionView();
  $('apply').onclick=()=>{
    if(!$('delay').reportValidity()||!$('actualDelay').reportValidity())return;
    alertsFor[f.key]={gate:$('ag').checked,status:$('as').checked,time:$('at').checked,delay:+$('delay').value,actualDelay:+$('actualDelay').value};
    save('alerts',alertsFor);extra.close();
  };
}
function editRules(){
  panel(tr('Airline and destination rules'),'<p>'+tr('Destination overrides airline, then the default applies.')+'</p>'+
    Object.entries(rules).map(([key,n])=>'<button data-drop="'+esc(key)+'">'+tr(key[0]==='D'?'Destination':'Airline')+' · '+esc(key.slice(2))+' · '+n+' '+tr('min')+' ×</button>').join('')+
    '<label><select id="kind"><option value="D">'+tr('Destination')+'</option><option value="A">'+tr('Airline')+'</option></select><input type="text" id="code" maxlength="3" placeholder="SHJ"></label>'+
    field('minutes','Check-in before departure (min)',prefs.lead)+button('put','Add'));
  const commit=()=>{save('leads',rules);editRules();refresh();offlineStatus()};
  body.querySelectorAll('[data-drop]').forEach(b=>b.onclick=()=>{delete rules[b.dataset.drop];commit()});
  $('put').onclick=()=>{
    const code=$('code').value.trim().toUpperCase(),k=$('kind').value,n=+$('minutes').value;
    if(!(k==='D'?/^[A-Z]{3}$/:/^[A-Z0-9]{2}$/).test(code)||!Number.isInteger(n)||n<15||n>360){
      $('code').setCustomValidity(tr('Invalid code or minutes'));$('code').reportValidity();$('code').setCustomValidity('');return;
    }
    rules[k+':'+code]=n;commit();
  };
}
const defaults=[{name:'Delayed departures',dir:2,delay:true},{name:'Arrivals within 45 min',dir:1,due:45}];
function passes(f){
  if(!preset)return true;
  const eta=f.est||f.t,now=Date.now();
  return (!preset.dir||preset.dir===(f.arr?1:2))&&(!preset.delay||f.state==='delay'||eta>f.t)&&
    (!preset.due||eta>=now&&eta<=now+preset.due*60000)&&
    (!preset.q||[f.num,f.route,f.airline,f.city,f.cityKa].join(' ').toLowerCase().includes(preset.q));
}
function choose(p){
  scrollTo(0,0);
  preset=preset===p?null:p;onlyPins=false;badge='';bar=null;folded.clear();
  prefs.direction=0;$('query').value='';change();
}
function filterEditor(){
  panel(tr('Filters'),defaults.map((p,i)=>button('default'+i,p.name)).join('')+
    saved.map((p,i)=>'<button data-delete="'+i+'">'+tr('Remove')+' · '+esc(p.name)+'</button>').join('')+
    '<label>'+tr('Name')+'<input id="fname" type="text" maxlength="35" required></label>'+
    '<label>'+tr('Direction')+'<select id="fdir">'+['Both','Arrivals','Departures'].map(t=>'<option>'+tr(t)+'</option>').join('')+'</select></label>'+
    '<label>'+tr('Find flights')+'<input id="fquery" type="text"></label>'+check('late','Delayed only',false)+field('due','Due within (min)',0)+button('create','Save filter'));
  $('fdir').selectedIndex=prefs.direction;$('fquery').value=$('query').value;
  defaults.forEach((p,i)=>$('default'+i).onclick=()=>{choose(p);extra.close()});
  body.querySelectorAll('[data-delete]').forEach(b=>b.onclick=()=>{
    const [p]=saved.splice(+b.dataset.delete,1);if(preset===p)preset=null;
    save('filters',saved);filterEditor();render();
  });
  $('create').onclick=()=>{
    if(!$('fname').reportValidity()||!$('due').reportValidity()||!$('fname').value.trim())return;
    saved.push({name:$('fname').value.trim(),dir:$('fdir').selectedIndex,delay:$('late').checked,due:+$('due').value,q:$('fquery').value.trim().toLowerCase()});
    save('filters',saved);choose(saved[saved.length-1]);extra.close();
  };
}
function tools(w,full){
  $('handover').setAttribute('aria-pressed',handover);
  $('handover').textContent=tr(handover?'1 duty':'2 duties');
  $('handover').setAttribute('aria-label',tr(handover?'Single duty':'Two-duty timeline'));
  $('shift').hidden=handover;
  const current=dutyDate(Date.now());
  $('shift').children[0].textContent=tr('On duty')+' · '+dutyName(current);
  $('shift').children[1].textContent=tr('Incoming')+' · '+dutyName(current+DAY);
  $('duty').textContent=handover||calendarDate!==null?dutyName(w.d)+(w.two?' → '+dutyName(w.two.d):''):'';
  $('calendar').setAttribute('aria-label',tr('Duty calendar')+' · '+dutyLabel(w.d));
  $('sort').textContent='↕ '+tr(activitySort?'Activity':'Schedule');
  $('sort').setAttribute('aria-label',tr(activitySort?'Passenger activity':'Schedule'));
  $('inbox').textContent=tr('Changes')+' · '+journal.filter(e=>!e.read).length;
  $('saved').innerHTML=(handover?'<button id="shared" aria-pressed="'+shared+'">'+tr('Shared flights only')+'</button>':'')+
    saved.map((p,i)=>'<button data-preset="'+i+'" aria-pressed="'+(p===preset)+'">'+esc(p.name)+'</button>').join('');
  if($('shared'))$('shared').onclick=()=>{shared=!shared;bar=null;folded.clear();render()};
  const list=full||[];
  $('mini').textContent=!list.length?tr(full?'No flights published':'Loading flights…'):tr('Arrivals')+' '+counts(list.filter(f=>f.arr)).remaining+' · '+tr('Departures')+' '+counts(list.filter(f=>!f.arr)).remaining+' ▾';
  $('mini').setAttribute('aria-label',(list.length?tr('Remaining')+' '+counts(list).remaining+' · ':'')+$('mini').textContent+' · '+tr('Show counts'));
}
function plot(){
  const max=Math.max(1,...bars.map(b=>b.rows.length));
  $('chart').innerHTML='<b>'+tr('Workload by half hour')+'</b>'+bars.map((b,i)=>
    '<button type="button" data-slot="'+i+'" class="slot" '+(b.rows.length?'':'disabled')+'><span>'+stamp(b.start)+'</span><span><i style="width:'+b.rows.length*100/max+'%"></i></span>'+b.rows.length+'</button>').join('');
}
$('chart').onclick=e=>{
  const b=e.target.closest('[data-slot]');if(!b)return;
  bar=bars[b.dataset.slot];badge='';onlyPins=false;folded.clear();$('info').close();render();scrollTo(0,0);
};
$('inbox').onclick=()=>history();
$('filters').onclick=filterEditor;
$('saved').onclick=e=>{if(e.target.dataset.preset!=null)choose(saved[e.target.dataset.preset])};
$('rules').onclick=editRules;
$('handover').onclick=()=>{handover=!handover;shared=false;bar=null;folded.clear();refresh()};
$('sort').onclick=()=>{prefs.activitySort=activitySort=!activitySort;folded.clear();change()};
let moving=false,expanded=false,touched=null,pressTimer,skipClick=false;
function sticky(){
  const away=scrollY>135&&$('sticky').getBoundingClientRect().top<=5||scrollY>270;
  if(scrollY<24)expanded=false;
  $('mini').hidden=!away||expanded;
  $('expanded').hidden=!$('mini').hidden;
  $('jump').hidden=!away||!shown.length;
}
addEventListener('scroll',sticky,{passive:true});
$('mini').onclick=()=>{expanded=true;sticky()};
$('jump').onclick=()=>{
  const now=Date.now();
  if(!shown.length)return;
  const best=shown.reduce((x,y)=>Math.abs(orderTime(x)-now)<=Math.abs(orderTime(y)-now)?x:y);
  for(const h of folded)if(h.startsWith(hourKey(best)))folded.delete(h);render();
  const node=$('board').querySelector('[data-row="'+shown.indexOf(best)+'"]');
  if(node)node.scrollIntoView({block:'center'});
};
function anchor(){
  const top=$('sticky').getBoundingClientRect().bottom;
  const node=touched?.node?.isConnected?touched.node:scrollY>135&&[...$('board').querySelectorAll('.flight')].find(b=>b.getBoundingClientRect().bottom>top);
  return node?{key:shown[node.dataset.row]?.key,y:node.getBoundingClientRect().top}:null;
}
function restore(a){
  if(!a)return;
  const node=$('board').querySelector('[data-row="'+shown.findIndex(f=>f.key===a.key)+'"]');
  if(node)scrollBy(0,node.getBoundingClientRect().top-a.y);
}
function quick(f){
  panel(f.num,button('fastPin',pins.has(f.key)?'Unpin flight':'Pin flight')+button('copy','Copy number')+button('share','Share'));
  $('fastPin').onclick=()=>{extra.close();togglePin(f);render()};
  async function copy(value){
    try{await navigator.clipboard.writeText(value);extra.close();notify(tr('Copied'))}
    catch{body.innerHTML='<textarea readonly></textarea>';body.firstChild.value=value;body.firstChild.select()}
  }
  $('copy').onclick=()=>copy(f.num);
  $('share').onclick=async()=>{
    const text=f.num+' · '+(f.arr?f.route+' → TBS':'TBS → '+f.route)+' · '+stamp(f.t)+(f.est?' · '+tr('Estimated')+' '+stamp(f.est):'');
    if(!navigator.share)return copy(text);
    try{await navigator.share({text});extra.close()}catch(e){if(e.name!=='AbortError')copy(text)}
  };
}
$('board').onpointerdown=e=>{
  const node=e.target.closest('.flight');skipClick=false;
  if(!node)return;
  touched={node,x:e.clientX,y:e.clientY};
  pressTimer=setTimeout(()=>{skipClick=true;quick(shown[node.dataset.row])},530);
};
$('board').onpointermove=e=>{if(touched&&Math.hypot(touched.x-e.clientX,touched.y-e.clientY)>10)clearTimeout(pressTimer)};
for(const ev of ['pointerup','pointercancel'])addEventListener(ev,()=>{
  clearTimeout(pressTimer);
  const keep=moving?anchor():null;
  touched=null;
  if(moving){
    moving=false;
    requestAnimationFrame(()=>{render();restore(keep)});
  }
});
$('board').oncontextmenu=e=>{if(e.target.closest('.flight'))e.preventDefault()};
const city=f=>ka&&f.cityKa?f.cityKa:f.city;
function cached(w,list=snapshots){
  if(w.one)return combine(w);
  const exact=list.find(s=>s.key===w.key);
  if(exact)return exact;
  // A previously fetched two-day response can cover the pre-shift morning.
  return list.find(s=>s.from<=w.start&&s.to>=w.queryEnd);
}
const pins=new Set(read('pins',[])),folded=new Set();
let badge='',onlyPins=false,plan='';
const category={counter:'Counter open',boarding:'Boarding',call:'Last call',cancel:'Cancelled',done:'Completed',divert:'Diverted',closed:'Excluded'};
const hourKey=f=>stamp(orderTime(f)).slice(0,-2)+'00';
function forecast(rows,all,w){
  bars=slots(rows,w,Date.now());
  const {openings,peak,start,end}=outlook(rows,w,Date.now());
  const lines=[tr('Last opening (inclusive)')+' · '+stamp(w.lastOpening-60000),tr('Counter openings within'),openings.map((v,i)=>(i+1)*30+' '+tr('min')+' · '+v).join('    '),'',
    tr('Peak overlap')+' · '+peak+' '+tr('flights'),peak?stamp(start)+' → '+localTime(end,start):'—',
    tr('Arrival window')+' · '+prefs.arrival+' '+tr('min'),tr('Check-in before departure (min)')+' · '+prefs.lead,'',tr('Published schedule')];
  for(const arr of [true,false]){
    const list=all.filter(f=>f.arr===arr);
    const first=list[0]?.t,last=list.at(-1)?.t;
    lines.push(tr(arr?'Arrivals':'Departures')+' · '+(!first?'—':stamp(first)+(first===last?'':' → '+localTime(last,first))));
  }
  plan=lines.join(String.fromCharCode(10));
  $('outlook').innerHTML='<span>'+tr('Outlook')+'</span><span>'+openings.join(' / ')+'</span>';
  $('outlook').setAttribute('aria-label',tr('Outlook')+' · '+tr('Counter openings within')+' '+openings.map((n,i)=>((i+1)*30)+' '+tr('min')+' · '+n).join(', '));
}
function summary(rows){
  function group(title,which,cls){
    const c=counts(which);
    return '<strong class="'+cls+'">'+(cls?icon(cls==='ARR'?'arrive':'depart'):'')+tr(title)+' '+(rows?c.remaining:'—')+'</strong>'+
      [['counter','Counter open'],['boarding','Boarding'],['call','Last call']].map(([k,label])=>cls?'<button data-status="'+cls+'-'+k+'" aria-pressed="'+(badge===cls+'-'+k)+'">'+pill(rows?'+'+c[k]:'—',glyph[k],k,tr(title)+' '+tr(label)+' '+(rows?c[k]:'—'))+'</button>':'<small>'+tr(k==='counter'?'Counter':label)+'</small>').join('');
  }
  const list=rows||[],c=counts(list);
  $('counts').innerHTML=group('Remaining',list,'')+(group('Arrivals',list.filter(f=>f.arr),'ARR'))+(group('Departures',list.filter(f=>!f.arr),'DEP'));
  $('metrics').innerHTML=['total','done','cancel','divert'].map(k=>pill((rows?c[k]:'—')+' '+tr(({total:'counted',done:'completed',cancel:'cancelled',divert:'diverted'})[k]||k),glyph[k]||'list',k)).join('');
}
function endpoint(f){
  if(!f.route)return tr(f.arr?'Arrival':'Departure');
  return ka?f.route+(f.arr?'-დან':'-ში'):(f.arr?'From ':'To ')+f.route;
}
function row(f,i,w,stale){
  const sharedTag=w.one&&included(f,w.one)&&included(f,w.two)?'<small>'+tr('Both duties')+'</small>':'';
  const when=orderTime(f),now=Date.now(),due=f.est||f.t;
  // Activity controls the section and date, even after a flight has finished.
  const completed=f.state==='done',actual=completed&&f.actual;
  const primary=actual||(completed?f.t:when),opening=activitySort&&!f.arr&&!completed;
  const label=actual?'Actual':opening?'Check-in opens':primary!==f.t?'Estimated':'Scheduled';
  const prefix=actual?tr('Actual')+' ':opening?icon('counter'):primary!==f.t?tr('Est.')+' ':'';
  const scheduled=primary!==f.t?'<small>'+tr('Sched.')+' '+localTime(f.t,when)+'</small>':'';
  const estimate=!actual&&f.est&&f.est!==primary&&f.est!==f.t?'<small class="estimate">'+tr('Est.')+' '+localTime(f.est,when)+'</small>':'';
  const eta=prefs.showEta&&open(f)&&!f.actual?'<small class="countdown '+(due+60000<=now?'warn':'')+'">'+countdown(due,now)+'</small>':'';
  const changes=prefs.showChanges&&f.delta?.length?changeNotice(f.delta):'';
  const meta=(prefs.showCheck&&f.checkin?pill(f.checkin,'counter','',tr('Check-in')+' '+f.checkin):'')+
    (prefs.showBags&&f.carousel?pill(f.carousel,'baggage','',tr('Carousel')+' '+f.carousel):'')+
    (prefs.showGate&&f.gate?pill(f.gate,'gate','',tr('Gate')+' '+f.gate):'');
  const route='<span class="'+dir(f)+'">'+icon(f.arr?'arrive':'depart')+esc(endpoint(f))+'</span>';
  return '<button class="flight" data-row="'+i+'"><span class="tile">'+mark(f)+'</span>'+
    '<span class="main"><span class="identity"><b>'+(pins.has(f.key)?'★ ':'')+esc(f.num)+' '+route+'</b>'+eta+'</span>'+
    '<span class="meta">'+status(f,stale)+meta+'</span>'+sharedTag+'</span>'+
    '<span class="end"><strong aria-label="'+tr(label)+' '+localTime(primary,when)+'">'+prefix+localTime(primary,when)+'</strong>'+
    scheduled+estimate+'</span>'+changes+'</button>';
}
function render(){
  if(touched){moving=true;return}
  const keep=anchor();
  const w=windowNow(),s=cached(w),offline=!navigator.onLine;
  $('period').innerHTML='<span>'+stamp(w.start)+'</span> → <span>'+stamp(w.end)+'</span>';
  $('sync').disabled=busy||offline;
  $('sync').classList.toggle('loading',busy);
  const stale=staleData(s);
  $('stamp').className=stale?'warn':'ok';
  $('stamp').textContent=(offline?tr('Offline'):busy?tr('Syncing'):error?tr('Retry'):!s?tr('Retry'):stale?tr('Saved'):'✓')+(s?' '+localTime(s.at,Date.now()):'');
  $('scope').textContent=prefs.all?tr('All flights'):tr('Active flights');
  $('scope').setAttribute('aria-pressed',prefs.all);
  for(const key of ['shift','direction'])Array.from($(key).children).forEach((b,i)=>b.setAttribute('aria-pressed',prefs[key]===i&&(key!=='shift'||calendarDate===null)));
  $('stamp').setAttribute('aria-label',tr('Flight data')+' · '+$('stamp').textContent);
  const match=(v,q)=>v.toLowerCase().includes(q.toLowerCase().trim());
  const full=s?dutyRows(w,s):undefined;
  const rows=full?.filter(f=>(!shared||!w.one||included(f,w.one)&&included(f,w.two))&&passes(f)&&(!prefs.direction||prefs.direction===(f.arr?1:2))&&
    match([f.num,f.route,f.airline,f.city,f.cityKa].join(' '),$('query').value)&&match(f.airline+' '+f.code,prefs.air)&&match(f.route+' '+f.city+' '+(f.cityKa||''),prefs.city)&&match(f.num,prefs.flight));
  summary(full?.length?full:null);tools(w,full);
  document.documentElement.dataset.density=prefs.density;
  document.documentElement.classList.toggle('black',prefs.black);
  document.querySelector('meta[name=theme-color]').content=prefs.black?'#000000':'#143854';
  forecast(rows||[],s?.rows||[],w);
  $('outlook').disabled=!full?.length;
  if(!full?.length){$('outlook').textContent=tr('Outlook');$('outlook').removeAttribute('aria-label')}
  $('groups').setAttribute('aria-pressed',prefs.groups);
  $('stars').textContent='★ '+tr('Pinned');
  $('stars').setAttribute('aria-pressed',onlyPins);
  $('reset').hidden=!badge&&!bar&&!preset;
  $('reset').textContent=(bar?stamp(bar.start)+' → '+clock(bar.end):preset?tr(preset.name):'')+' ×';
  if(badge)$('reset').textContent=tr(badge.startsWith('ARR-')?'Arrivals':'Departures')+' · '+tr(category[badge.split('-')[1]])+' ×';
  const summaryOnly=prefs.summary&&!badge&&!onlyPins&&!bar&&!preset&&!$('query').value;
  shown=summaryOnly?[]:(rows||[]).filter(f=>bar?spans(f,w,bar.start,bar.end):badge?dir(f)+'-'+f.state===badge:onlyPins?pins.has(f.key):prefs.all||open(f));
  // Shared flights stay with the outgoing duty. The incoming section
  // contains only additional flights, even with overlapping windows.
  const side=f=>w.two&&!included(f,w.one)?1:0;
  shown.sort((a,b)=>side(a)-side(b)||orderTime(a)-orderTime(b)||a.t-b.t);
  $('matches').hidden=!($('query').value||prefs.air||prefs.flight||prefs.city||bar||preset||badge||shared||onlyPins||prefs.direction);
  $('matches').textContent=tr('Matches')+' '+shown.length;
  $('options').style.color=prefs.air||prefs.city||prefs.flight||prefs.summary?'#ffcf75':'';
  const buckets=new Map();
  const marker=win=>'<div class="boundary">'+dutyLabel(win.d)+' → '+stamp(win.end)+'</div>';
  const section=f=>hourKey(f)+'|'+side(f);
  if(prefs.groups)for(const f of shown)buckets.set(section(f),(buckets.get(section(f))||0)+1);
  $('board').innerHTML=(w.two?marker(w.one):'')+shown.map((f,i)=>{
    const split=side(f)&&(!i||!side(shown[i-1]));
    const prefix=split?marker(w.two):'';
    const total=!i&&$('matches').hidden?'<span>'+shown.length+' '+tr('flights')+'</span>':'';
    const day=i&&!split&&iso(orderTime(shown[i-1]))===iso(orderTime(f))?'':'<div class="day">'+heading(orderTime(f))+total+'</div>';
    if(!prefs.groups)return prefix+day+row(f,i,w,stale);
    const h=section(f),closed=folded.has(h);
    const title=i&&section(shown[i-1])===h?'':'<button class="hour" data-hour="'+h+'" aria-expanded="'+!closed+'">'+(closed?'▸':'▾')+' '+hourKey(f).slice(-5)+' · '+buckets.get(h)+'</button>';
    return prefix+day+title+(closed?'':row(f,i,w,stale));
  }).join('')+(w.two&&!shown.some(side)?marker(w.two):'');
  sticky();restore(keep);
  // Keep the open route panel in sync. Never replace a nested note editor.
  if(displayedFlight&&$('details').open&&!extra.open&&s){
    const latest=s.rows.find(row=>row.key===displayedFlight.key);
    if(latest&&latest!==displayedFlight){
      const scroll=$('details').scrollTop,focus=document.activeElement?.id;
      const zoom=$('logo')?.classList.contains('zoom');
      details(latest);
      if(zoom){$('logo').classList.add('zoom');$('logo').setAttribute('aria-pressed','true')}
      if(focus)$(focus)?.focus({preventScroll:true});
      $('details').scrollTop=scroll;
    }else if(latest){
      const badge=$('details').querySelector('.line .pill');
      if(badge)badge.outerHTML=status(latest,stale);
    }
  }
  const empty=summaryOnly?'Summary only':shown.length?'':full?.length?'No matching flights':'No published flights for this duty';
  $('notice').textContent=!s?(offline?tr('No schedule saved for this duty'):error?tr('Refresh failed')+' · '+tr('Check your connection and try again.'):tr('Loading flights…')):
    [stale&&tr('Times keep updating. Status and gate are from the last sync.'),empty&&tr(empty),
      error&&!offline&&tr('Refresh failed'),!writable&&tr('Storage unavailable')].filter(Boolean).join('\n');
}
function remember(w,rows){
  if(!rows.length&&cached(w)?.rows.length)throw Error(tr('No flights published'));
  const previous=new Map();
  for(const snap of snapshots)for(const f of snap.rows)if(!previous.has(f.key))previous.set(f.key,f);
  const alerts=[];
  for(const f of rows){
    const old=previous.get(f.key);
    if(old===f)continue;
    f.delta=changes(old,f);
    if(f.delta.length)journal.unshift({key:f.key,num:f.num,at:Date.now(),fields:f.delta,read:false});
    if(!quiet(prefs,Date.now())&&f.delta.length&&pins.has(f.key)&&shouldAlert(f.delta,alertsFor[f.key],f)){
      const message=f.num+' · '+tr(f.arr?'Arrival':'Departure')+' · '+desc(f.delta.filter(field=>shouldAlert([field],alertsFor[f.key],f)));
      alerts.push(message);
      if(window.Notification?.permission==='granted'&&navigator.serviceWorker){
        navigator.serviceWorker.ready.then(r=>r.showNotification('TBS Flights',{body:message,tag:f.key,icon:'./icon-192.png'})).catch(()=>{});
      }
    }
  }
  save('journal',journal);
  for(const snap of snapshots){
    const updated=new Map(rows.map(f=>[f.key,f]));
    snap.rows=snap.rows.map(f=>updated.get(f.key)||f);
  }
  if(alerts.length)chime();
  trimHistory();
  if(alerts.length)notify(alerts.join(String.fromCharCode(10)));
  const midnight=t=>Math.floor((t+14400000)/86400000)*86400000-14400000;
  const entry={key:w.key,at:Date.now(),from:midnight(w.start),to:midnight(w.queryEnd-1)+86400000,rows};
  rememberReport(w,entry);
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
    const windows=w.one?[w.one,w.two]:[w];
    const results=await Promise.all(windows.map(win=>flights(win,ac.signal)));
    if(controller!==ac)return;
    const seen=new Map();
    windows.forEach((win,i)=>remember(win,results[i].map(f=>{
      if(!seen.has(f.key))seen.set(f.key,f);
      return seen.get(f.key);
    })));
  }catch(e){if(controller===ac)error=ac.signal.aborted?'Timed out':e.message}
  finally{clearTimeout(timer);if(controller===ac){busy=false;render()}}
}
$('details').onclose=()=>{if(!$('details').open)displayedFlight=null};
function details(f){
  displayedFlight=f;
  const airport=(code,city)=>'<div><b>'+esc(code||'—')+'</b><small>'+flag(code)+' '+esc(city)+'</small></div>';
  const tbs=airport('TBS',tr('Tbilisi')),other=airport(f.route,city(f));
  const time=(label,t)=>'<div>'+label+'<b>'+clock(t)+'</b>'+(date(t)!==date(f.t)?date(t):'')+'</div>';
  const fact=(key,v)=>v?'<div class="line fact"><span>'+key+'</span><b>'+esc(v)+'</b></div>':'';
  const ref=f.actual||f.est,delta=ref?Math.trunc((ref-f.t)/60000):0;
  const d=$('details'),snap=cached(windowNow());
  d.innerHTML='<div class="brand"><button id="logo" disabled aria-label="'+tr("Expand airline logo")+'">'+mark(f)+'</button><div><strong>'+esc(f.num)+'</strong><small>'+esc(f.airline)+'</small></div><button id="close" aria-label="'+tr("Close")+'">'+icon('close')+'</button></div>'+
    '<div class="hero"><div class="route">'+(f.arr?other:tbs)+'<span></span>'+icon('plane')+'<span></span>'+(f.arr?tbs:other)+'</div></div>'+
    '<div class="settings"><div class="line"><b>'+date(f.t)+(f.arr?' · '+tr('Arrival'):' · '+tr('Departure'))+'</b>'+status(f,staleData(snap))+'</div>'+
    (snap?'<small class="lastReport">'+tr('Last sync')+' · '+stamp(snap.at)+' · '+tr('Tbilisi time')+'</small>':'')+'<div class="times">'+time(tr('Scheduled'),f.t)+(f.actual||ref&&ref!==f.t?time(f.actual?tr('Actual'):tr('Estimated'),ref):'')+'</div>'+
    (delta?'<div class="line fact">'+tr("Difference")+pill((delta>0?'+':'−')+duration(delta),'clock',delta>0?'delay':'done')+'</div>':'')+
    (f.actual&&f.est&&f.est!==f.t&&f.est!==f.actual?fact(tr('Estimated'),stamp(f.est)):'')+fact(tr('Gate'),f.gate)+fact(tr('Check-in counter'),f.checkin)+fact(tr('Carousel'),f.carousel)+'</div>';
  const active=windowNow();
  const duties=(active.two?[active.one,active.two]:[active]).filter(win=>included(f,win)).map(win=>dutyLabel(win.d));
  d.querySelector('.settings').insertAdjacentHTML('beforeend',fact(tr('Included in'),duties.join('\n')));
  const state=category[f.state]||'Remaining';
  const count=(['counter','boarding','call'].includes(f.state)?tr('Separate')+' · ':'')+tr(state);
  d.querySelector('.settings').insertAdjacentHTML('beforeend',fact(tr('Counted as'),count)+
    (f.arr?fact(tr('Scheduled arrival'),stamp(f.t)):fact(tr('Passenger window'),stamp(activity(f,windowNow()))+' → '+localTime(Math.max(f.t,f.est||0),activity(f,windowNow()))))+
    '<div class="flight-actions"><button class="primary" id="pin"></button>'+button('events','History')+button('alarm','Alerts')+'</div><div class="permission" id="pinState" role="status"></div>');
  const local=notes[f.key]||{},n=local.seats||f.seats;
  d.querySelector('.settings').insertAdjacentHTML('beforeend',fact(tr('Aircraft type'),local.type||f.type)+fact(tr('Registration'),local.reg||f.reg)+fact(tr('Seats'),n)+
    (n?fact(tr('Estimated passengers'),Math.round(n*prefs.load/100)+' ('+prefs.load+'%)'):'')+fact(tr('Flight notes'),local.note)+button('annotateFlight','Notes and aircraft'));
  $('annotateFlight').onclick=()=>annotate(f);
  $('events').onclick=()=>history(f.key);
  $('alarm').onclick=()=>alertOptions(f);
  const pin=$('pin');
  const labelPin=()=>{$('pinState').hidden=$('alarm').hidden=!pins.has(f.key);permissionView();return pin.textContent=(pins.has(f.key)?'★ '+tr('Unpin flight'):'☆ '+tr('Pin flight'))};
  labelPin();
  pin.onclick=()=>{togglePin(f);labelPin();render()};
  $('close').onclick=()=>d.close();
  $('logo').onclick=e=>{
    d.scrollTop=0;
    e.currentTarget.setAttribute('aria-pressed',e.currentTarget.classList.toggle('zoom'));
  };
  if(!d.open)d.showModal();
  d.scrollTop=0;
}
function permissionView(){
  const supported=window.isSecureContext&&window.Notification&&navigator.serviceWorker&&
    typeof Notification.requestPermission==='function'&&typeof window.ServiceWorkerRegistration?.prototype.showNotification==='function';
  const state=supported?Notification.permission:'unsupported';
  const ios=/iPhone|iPad|iPod/.test(navigator.userAgent)||(navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1);
  const canInstall=ios&&!navigator.standalone&&!matchMedia('(display-mode: standalone)').matches;
  for(const node of document.querySelectorAll('.permission')){
    const hint=state==='denied'?'Allow notifications in site settings.':state==='unsupported'&&canInstall?'Add to Home Screen to enable notifications.':'';
    node.innerHTML='<b class="'+(state==='granted'?'ok':'warn')+'">'+tr(state==='granted'?'Notifications on':'Alerts in app only')+'</b>'+
      (hint?'<small>'+tr(hint)+'</small>':'');
    if(state==='default'){
      const ask=document.createElement('button');
      ask.type='button';ask.textContent=tr('Enable notifications');
      ask.onclick=askPermission;
      node.append(ask);
    }
  }
}
async function askPermission(){
  try{await Notification.requestPermission()}catch{notify(tr('Alerts in app only'))}
  permissionView();
}
function togglePin(f){
  if(pins.has(f.key))pins.delete(f.key);
  else{
    pins.add(f.key);
    permissionView();
    if(!read('requested',false)&&$('permission').querySelector('button')){
      save('requested',true);askPermission();
    }else if(window.Notification?.permission!=='granted')notify(tr('Alerts in app only'));
  }
  save('pins',[...pins]);
}
addEventListener('focus',permissionView);
permissionView();
function notify(message){$('alerts').textContent=message+' ×';$('alerts').hidden=false}
$('alerts').onclick=()=>$('alerts').hidden=true;
$('outlook').onclick=()=>{
  $('infoTitle').textContent=tr('Outlook');
  $('infoText').textContent=plan;plot();$('info').showModal();$('info').scrollTop=0;
};
$('groups').onclick=()=>{prefs.groups=!prefs.groups;folded.clear();change()};
$('stars').onclick=()=>{bar=preset=null;onlyPins=!onlyPins;badge='';folded.clear();render()};
$('reset').onclick=()=>{badge='';bar=preset=null;render()};
$('counts').onclick=e=>{
  const b=e.target.closest('[data-status]');
  if(!b)return;
  const [leg]=b.dataset.status.split('-');
  if(prefs.direction&&prefs.direction!==(leg==='ARR'?1:2)){
    prefs.direction=0;save('settings',prefs);
  }
  bar=preset=null;badge=badge===b.dataset.status?'':b.dataset.status;
  onlyPins=false;folded.clear();render();window.scrollTo(0,0);
};
$('board').onclick=e=>{
  if(skipClick){skipClick=false;return}
  const header=e.target.closest('[data-hour]');
  if(header){
    const h=header.dataset.hour;
    if(folded.has(h))folded.delete(h);else folded.add(h);
    render();return;
  }
  const b=e.target.closest('[data-row]');if(b)details(shown[b.dataset.row])};
function change(){save('settings',prefs);render()}
for(const k of ['shift','direction'])Array.from($(k).children).forEach((b,i)=>b.onclick=()=>{
  bar=preset=null;badge="";onlyPins=false;folded.clear();if(k==='shift'){calendarDate=null;prefs.incoming=dutyDate(Date.now())+DAY}
  prefs[k]=i;change();if(k==='shift')refresh();
});
$('scope').onclick=()=>{onlyPins=false;badge="";prefs.all=!prefs.all;change()};
$('sync').onclick=refresh;
$('query').oninput=render;
$('stamp').onclick=()=>{
  if(error&&navigator.onLine&&!busy){refresh();return}
  $('infoTitle').textContent=tr('Flight data');
  $('chart').innerHTML='';const s=cached(windowNow());
  $('infoText').textContent=(s?tr('Last sync')+' '+stamp(s.at)+' · '+tr('Tbilisi time')+'. ':tr('No saved data.')+' ')+(error?tr('Refresh failed'):'')+(navigator.onLine?'':' '+tr('Offline')+'.')+(s&&staleData(s)?' '+tr('Times keep updating. Status and gate are from the last sync.'):'');
  $('info').showModal();$('info').scrollTop=0;
};
$('language').value=ka?'ka':'en';
$('language').onchange=()=>{
  try{localStorage.setItem('tbs.language',$('language').value);location.reload()}
  catch{$('notice').textContent=tr('Storage unavailable')}
};
for(const k of ['startMin','lastMin','muteFrom','muteTo']){
  const input=$(k);
  input.value=new Date(prefs[k]*60000).toISOString().slice(11,16);
  input.oninput=()=>{
    input.setCustomValidity('');
    if(/^\d:/.test(input.value))input.value='0'+input.value;
    const digits=input.value.replace(/[^0-9]/g,'').slice(0,4);
    const formatted=digits.length>2?digits.slice(0,2)+':'+digits.slice(2):digits;
    if(input.value!==formatted)input.value=formatted;
  };
  input.onchange=()=>{
    if(!input.validity.valid){
      input.setCustomValidity(tr('Use 24-hour time (HH:mm).'));input.reportValidity();return;
    }
    const [h,m]=input.value.split(':').map(Number);
    prefs[k]=60*h+m;
    change();
    if(k==='startMin'||k==='lastMin'){offlineStatus();refresh()}
  };
}
$('prefs').addEventListener('invalid',e=>{const part=e.target.closest('details');if(part)part.open=true},true);
$('prefs').onclose=()=>{
  for(const el of $('prefs').querySelectorAll('input:invalid')){
    el.setCustomValidity('');
    el.value=el.classList.contains('clock')?new Date(prefs[el.id]*60000).toISOString().slice(11,16):prefs[el.id];
  }
};
$('options').onclick=()=>{permissionView();$('prefs').showModal();$('prefs').scrollTop=0};
for(const k of ['auto','summary','air','city','flight','black','showCheck','showGate','showBags','showEta','showChanges']){
  const attr=typeof prefs[k]==='boolean'?'checked':'value';
  $(k)[attr]=prefs[k];$(k).oninput=()=>{prefs[k]=$(k)[attr];change()};
}
$('density').value=prefs.density;
$('density').onchange=()=>{
  prefs.density=$('density').value;
  change();
};
$('clear').onclick=()=>{bar=preset=null;badge='';onlyPins=false;for(const k of ['city','flight','air'])prefs[k]=$(k).value='';$('query').value='';change()};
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
  if(windowNow().key!==requested||(!busy&&prefs.auto&&Date.now()-lastTry>=prefs.refreshMin*60000))refresh();
  else render();
}
addEventListener('online',refresh);
addEventListener('offline',()=>{controller?.abort();render()});
document.addEventListener('visibilitychange',tick);
setInterval(tick,30000);
refresh();
