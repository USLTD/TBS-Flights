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
  $('manage').textContent=native?'Offline access':'Install & offline access';
  $('setupTitle').textContent=native?'Offline access':'Install TBS Flights';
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
    const li=document.createElement('li');li.textContent=t;return li;
  }));
}
addEventListener('beforeinstallprompt',e=>{e.preventDefault();deferred=e;updateGuide()});
addEventListener('appinstalled',()=>{installed=true;deferred=null;updateGuide()});
standalone.addEventListener('change',updateGuide);
export function offlineStatus(){
  if(!readShifts)return;
  const shifts=readShifts();
  const rows=[['App files',workerState],['Current shift',shifts[0]],['Next shift',shifts[1]]];
  $('storage').replaceChildren(...rows.map(([label,value])=>{
    const row=document.createElement('div'),state=document.createElement('b');
    state.textContent=value||'Not saved';
    state.className=value&&(label!=='App files'||value==='Ready')?'ok':'warn';
    row.append(label,state);return row;
  }));
  $('prepare').disabled=saving||!navigator.onLine;
  $('prepare').textContent=saving?'Saving…':!navigator.onLine?'Offline':shifts.every(Boolean)?'Refresh both shifts':'Save both shifts offline';
}
async function register(){
  if(!isSecureContext||!navigator.serviceWorker||!window.caches){
    workerState='Unavailable';offlineStatus();return;
  }
  const sw=navigator.serviceWorker;
  let controlled=!!sw.controller;
  sw.addEventListener('controllerchange',()=>{
    if(controlled)location.reload();
    controlled=true;
  });
  try{
    await sw.register('./sw.js',{updateViaCache:'none'});
    const registration=await sw.ready;
    const channel=new MessageChannel();
    channel.port1.onmessage=e=>{workerState=e.data?'Ready':'Incomplete';offlineStatus();channel.port1.close()};
    registration.active.postMessage('check-shell',[channel.port2]);
    setTimeout(()=>{if(workerState==='Preparing…'){workerState='Reload to check';offlineStatus()}},6000);
  }catch{workerState='Unavailable';offlineStatus()}
}
export function setup(read,prepare){
  readShifts=read;
  updateGuide();
  const show=()=>{
    $('prefs').close();
    updateGuide();offlineStatus();$('setup').showModal();
  };
  $('install').onclick=show;
  $('manage').onclick=show;
  $('prompt').onclick=async()=>{
    const event=deferred;
    if(!event)return;
    deferred=null;
    try{
      await event.prompt();
      const choice=await event.userChoice;
      if(choice.outcome==='accepted')$('setup').close();
    }catch{$('result').textContent='Use the browser menu to install.'}
    finally{updateGuide()}
  };
  $('prepare').onclick=async()=>{
    if(saving)return;
    saving=true;$('result').textContent='';offlineStatus();
    try{
      navigator.storage?.persist?.().catch(()=>{});
      const ok=await prepare();
      $('result').textContent=ok?'Both schedules saved.':'Some flights could not be saved. Check the saved times above.';
    }catch{$('result').textContent='Saving failed. Try again online.'}
    finally{saving=false;offlineStatus()}
  };
  addEventListener('online',offlineStatus);
  addEventListener('offline',offlineStatus);
  register();
}
