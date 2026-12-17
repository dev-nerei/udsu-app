const release=10
const version='udsu-shell-'+release
const root=new URL('./',self.location)
const files=["./resources.js","./logo_white.png","./logo_teal.png",...["regular","medium","semibold","bold","extrabold"].map(n=>"./inter_"+n+".woff2"),'./','./index.html','./app.js','./app.css','./icon.png','./app.webmanifest']
const paths=new Set(files.map(path=>new URL(path,root).pathname))
self.addEventListener('install',event=>event.waitUntil((async()=>{
  const cache=await caches.open(version)
  await cache.addAll(files.map(path=>new URL(path+'?v='+release,root).href))
  await self.skipWaiting()
})()))
self.addEventListener('activate',event=>event.waitUntil((async()=>{
  for (const key of await caches.keys()) if (key.startsWith('udsu-shell-') && key!==version) await caches.delete(key)
  await self.clients.claim()
})()))
self.addEventListener('fetch',event=>{
  const url=new URL(event.request.url)
  if (event.request.method!=='GET'||!paths.has(url.pathname)||url.origin!==root.origin) return
  event.respondWith(caches.open(version).then(cache=>cache.match(event.request,{ignoreSearch:true})).then(r=>r||fetch(event.request)))
})
