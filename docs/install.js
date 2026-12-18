import {tr} from './lang.js';
const $=id=>document.getElementById(id);
const standalone=matchMedia('(display-mode: standalone)');
const ios=/iPhone|iPod|iPad/.test(navigator.userAgent)||
  (navigator.platform==='MacIntel'&&navigator.maxTouchPoints>1);
let installed=false,deferred,readShifts,workerState='Preparing…',saving=false;
const launched=()=>installed||standalone.matches||navigator.standalone===true;
function updateGuide(){
  const native=launched();
  $('install').hidden=native;
  $('guide').hidden=native;
  $('manage').textContent=native?tr('Offline access'):tr('Install & offline access');
  $('setupTitle').textContent=native?tr('Offline access'):tr('Install TBS Flights');
  $('setup').querySelector('h3').hidden=native;
  $('prompt').hidden=!deferred;
  const instructions=ios?[
    'Open this page in Safari and tap Share.',
    'Choose Add to Home Screen.',
    'Turn on Open as Web App if shown, then tap Add.'
  ]:/Android/.test(navigator.userAgent)?[
    'Open this page in Chrome and tap the ⋮ menu.',
    'Choose Add to Home screen, then Install.'
  ]:/Safari/.test(navigator.userAgent)&&!/Chrome|Chromium/.test(navigator.userAgent)?[
    'In Safari, choose File → Add to Dock, then Add.'
  ]:['Use the install icon in the address bar or the browser’s Install app menu. If unavailable, open this site in Chrome or Edge.'];
  $('steps').replaceChildren(...(deferred?[]:instructions).map(t=>{
    const li=document.createElement('li');li.textContent=tr(t);return li;
  }));
}
addEventListener('beforeinstallprompt',e=>{e.preventDefault();deferred=e;updateGuide()});
addEventListener('appinstalled',()=>{installed=true;deferred=null;updateGuide()});
standalone.addEventListener('change',updateGuide);
export function offlineStatus(){
  if(!readShifts)return;
  const shifts=readShifts();
  const rows=[['App files',workerState],['On duty',shifts[0]],['Incoming',shifts[1]]];
  $('storage').replaceChildren(...rows.map(([label,value])=>{
    const row=document.createElement('div'),state=document.createElement('b');
    state.textContent=tr(value||'Not saved');
    state.className=value&&(label!=='App files'||value==='Ready')?'ok':'warn';
    row.append(tr(label),state);return row;
  }));
  $('prepare').disabled=saving||!navigator.onLine;
  $('prepare').textContent=saving?tr('Saving…'):!navigator.onLine?tr('Offline'):shifts.every(Boolean)?tr('Refresh both duties'):tr('Save both duties offline');
}
let registration,checking=false;
function showUpdate(){
  $('upgrade').hidden=false;
  updateState();
}
function updateState(label){
  const ready=!$('upgrade').hidden;
  $('checkApp').textContent=tr(ready?'Reload':'Check for updates');
  $('checkApp').disabled=checking||(!ready&&(!registration||!navigator.onLine));
  $('appState').textContent=tr(ready?'Update available':!navigator.onLine?'Offline':label||'');
}
async function checkApp(){
  if(!$('upgrade').hidden){location.reload();return}
  if(!registration||checking||!navigator.onLine)return;
  checking=true;updateState('Checking for updates…');
  let label='Update check failed';
  try{
    const previous=registration.active;
    await registration.update();
    const worker=registration.installing||registration.waiting||
      (registration.active!==previous?registration.active:null);
    if(worker?.state==='installed')worker.postMessage('activate');
    if(worker)await new Promise(resolve=>{
      const done=()=>{clearTimeout(timer);worker.removeEventListener('statechange',onstate);resolve()};
      const onstate=()=>{if(['activated','redundant'].includes(worker.state))done()};
      const timer=setTimeout(done,12000);
      worker.addEventListener('statechange',onstate);onstate();
    });
    if(!worker)label='Up to date';
    else if(worker.state==='activated'&&previous&&worker!==previous)showUpdate();
    else if(worker.state==='installed'||worker.state==='activating')label='Finishing update…';
    else if(worker.state==='installing')label='Downloading update…';
  }catch{}
  finally{checking=false;updateState(label)}
}
async function register(){
  $('checkApp').onclick=checkApp;
  updateState('Preparing…');
  for(const type of ['offline','online'])addEventListener(type,()=>updateState());

  if(!isSecureContext||!navigator.serviceWorker||!window.caches){
    workerState='Unavailable';offlineStatus();updateState(workerState);return;
  }
  $('reload').onclick=()=>location.reload();
  const sw=navigator.serviceWorker;
  let current=sw.controller;
  sw.addEventListener('controllerchange',()=>{
    if(current&&sw.controller&&sw.controller!==current)showUpdate();
    current=sw.controller;
  });
  try{
    const existing=await sw.getRegistration();
    if(!existing||navigator.onLine)try{await sw.register('./sw.js',{updateViaCache:'none'})}catch(e){if(!existing)throw e}
    registration=await sw.ready;
    // A replacement can activate before controllerchange reaches this tab.
    // Ignore first installation, and never offer to reload an incomplete shell.
    function watchReplacement(){
      const next=registration.installing||registration.waiting;
      if(!next||!registration.active||next===registration.active)return;
      const changed=()=>{
        if(next.state==='installed'){
          // Installation has finished. Only offer Reload after activation.
          next.postMessage('activate');
          updateState('Finishing update…');
        }
        if(next.state==='activated')showUpdate();
        if(next.state==='redundant')updateState('Update check failed');
        if(['activated','redundant'].includes(next.state))next.removeEventListener('statechange',changed);
      };
      next.addEventListener('statechange',changed);changed();
    }
    registration.addEventListener('updatefound',watchReplacement);
    watchReplacement();
    updateState();
    const check=()=>{if(navigator.onLine&&!document.hidden)registration.update().catch(()=>{})};
    setInterval(check,3600000);
    addEventListener('online',check);
    document.addEventListener('visibilitychange',check);
    const channel=new MessageChannel();
    channel.port1.onmessage=e=>{workerState=e.data?'Ready':'Incomplete';offlineStatus();channel.port1.close()};
    registration.active.postMessage('check-shell',[channel.port2]);
    setTimeout(()=>{if(workerState==='Preparing…'){workerState='Reload to check';offlineStatus()}},6000);
  }catch{workerState='Unavailable';offlineStatus();updateState(workerState)}
}
export function setup(read,prepare){
  readShifts=read;
  updateGuide();
  const show=()=>{
    $('prefs').close();
    updateGuide();offlineStatus();$('setup').showModal();
  };
  $('install').onclick=()=>deferred?requestInstall():show();
  $('manage').onclick=show;
  const requestInstall=async()=>{
    const event=deferred;
    if(!event)return;
    deferred=null;
    try{
      await event.prompt();
      const choice=await event.userChoice;
      if(choice.outcome==='accepted')$('setup').close();
    }catch{if(!$('setup').open)show();$('result').textContent=tr('Use the browser menu to install.')}
    finally{updateGuide()}
  };
  $('prompt').onclick=requestInstall;
  androidBanner();
  $('prepare').onclick=async()=>{
    if(saving)return;
    saving=true;$('result').textContent='';offlineStatus();
    try{
      navigator.storage?.persist?.().catch(()=>{});
      const ok=await prepare();
      $('result').textContent=ok?tr('Both schedules saved.'):tr('Some flights could not be saved. Check the saved times above.');
    }catch{$('result').textContent=tr('Saving failed. Try again online.')}
    finally{saving=false;offlineStatus()}
  };
  addEventListener('online',offlineStatus);
  addEventListener('offline',offlineStatus);
  register();
}

// GitHub release assets redirect across origins. Discover the signed APK
// via GitHub's CORS-enabled JSON API and navigate directly to the asset.
async function androidBanner(){
  if(!/Android/i.test(navigator.userAgent)&&navigator.userAgentData?.platform!=='Android')return;
  const banner=$('android'),link=$('nativeLink');
  $('install').textContent=tr('Install web app');
  let dismissed=false,ready=false;
  try{dismissed=localStorage.getItem('tbs.hideAndroid')==='1'}catch{}
  function display(){
    banner.hidden=dismissed||!ready||!navigator.onLine;
    link.hidden=!navigator.onLine;
  }
  $('dismiss').onclick=()=>{
    dismissed=true;display();
    try{localStorage.setItem('tbs.hideAndroid','1')}catch{}
  };
  display();
  const repo='USLTD/TBS-Flights';
  function show(release){
    const tag=release?.tag_name;
    if(!/^v\d+\.\d+\.\d+(-dev\.\d+)?$/.test(tag)||!Array.isArray(release.assets))return false;
    const name='TBS-Flights-'+tag.split('-')[0]+'.apk';
    const uploaded=a=>!a.state||a.state==='uploaded';
    const apk=release.assets.find(a=>a.name===name&&uploaded(a));
    const url='https://github.com/'+repo+'/releases/download/'+tag+'/'+name;
    if(apk?.browser_download_url!==url||!release.assets.some(a=>a.name==='latest.json'&&uploaded(a)))return false;
    const version=tag.replace('-dev.',' · '+tr('Preview')+' ');
    const size=apk.size>0?' · '+Math.ceil(apk.size/1024)+' KiB':'';
    $('apk').href=link.href=url;
    $('apkVersion').textContent=version+size;
    link.textContent=tr('Download APK')+' · '+version;
    ready=true;display();
    return true;
  }
  try{show(JSON.parse(localStorage.getItem('tbs.apk')))}catch{}
  async function lookup(){
    if(!navigator.onLine)return;
    try{
      const res=await fetch('https://api.github.com/repos/'+repo+'/releases?per_page=10',{credentials:'omit'});
      if(!res.ok)return;
      const releases=await res.json();
      const match=releases.filter(r=>!r.draft).sort((a,b)=>Date.parse(b.published_at)-Date.parse(a.published_at)).find(show);
      if(match)localStorage.setItem('tbs.apk',JSON.stringify(match));
    }catch{}
  }
  addEventListener('offline',display);
  addEventListener('online',()=>{display();lookup()});
  lookup();
}
