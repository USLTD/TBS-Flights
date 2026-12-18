const prefix='tbs-flights-'+self.registration.scope;
const shell=prefix+'-shell-23',logos=prefix+'-logos';
const assets=['./','./index.html','./app.js','./lang.js','./install.js','./maskable.png','./data.js','./duty.js','./style.css','./icons.js','./manifest.webmanifest','./apple-touch-icon.png','./icon-192.png','./icon-512.png'];
self.addEventListener('install',e=>e.waitUntil((async()=>{
  const cache=await caches.open(shell);
  await cache.addAll(assets.map(path=>new Request(path,{cache:'reload'})));
  await self.skipWaiting();
})()));
self.addEventListener('activate',e=>e.waitUntil((async()=>{
  for(const k of await caches.keys())if(k.startsWith(prefix+'-shell-')&&k!==shell)await caches.delete(k);
  await self.clients.claim();
})()));
async function logo(req){
  const c=await caches.open(logos),hit=await c.match(req);
  if(hit)return hit;
  // A slow optional image must not leave a fetch event pending during an update.
  const ac=new AbortController(),timeout=setTimeout(()=>ac.abort(),5000);
  try{
    const res=await fetch(req,{signal:ac.signal});
    if(res.ok||res.type==='opaque'){
      try{
        await c.put(req,res.clone());
        const keys=await c.keys();
        for(const k of keys.slice(0,Math.max(0,keys.length-48)))await c.delete(k);
      }catch{}
    }
    return res;
  }catch{
    // Keep the inline plane and let the next refresh retry. A network error
    // response from a worker also raises a page error in WebKit.
    return new Response(null,{status:204,headers:{'Cache-Control':'no-store'}});
  }finally{clearTimeout(timeout)}
}
self.addEventListener('fetch',e=>{
  const req=e.request;
  if(req.method!=='GET')return;
  if(req.destination==='image'&&req.url.startsWith('https://mobileapp.tavitlab.com/airlines-new/')){
    e.respondWith(logo(req));return;
  }
  if(!req.url.startsWith(self.registration.scope))return;
  e.respondWith((async()=>{
    const cache=await caches.open(shell);
    return await cache.match(req.mode==='navigate'?'./':req,{ignoreSearch:true})||fetch(req);
  })());
});
self.addEventListener('message',e=>{
  if(e.data==='activate'){e.waitUntil(self.skipWaiting());return}
  if(e.data!=='check-shell'||!e.ports[0])return;
  e.waitUntil((async()=>{
    const c=await caches.open(shell);
    const files=await Promise.all(assets.map(path=>c.match(path)));
    e.ports[0].postMessage(files.every(Boolean));
  })());
});
