import assert from 'node:assert/strict'
import handler,{RefreshGate} from './refresh.mjs'
const store=new Map()
const a='a'.repeat(24), b='b'.repeat(24)
let now=Date.now(), alarm,gate
Date.now=()=>now
const keys=await crypto.subtle.generateKey({name:'RSASSA-PKCS1-v1_5',hash:'SHA-256',modulusLength:2048,publicExponent:new Uint8Array([1,0,1])},true,['sign','verify'])
const key=Buffer.from(await crypto.subtle.exportKey('pkcs8',keys.privateKey)).toString('base64')
const env={GITHUB_APP:JSON.stringify({id:42,installation:123,key})}
const address='https://dev-nerei.github.io'
const req=(path,origin=address,method='POST',scope=a)=>new Request('https://worker.test/'+path,{
  method,body:method==='POST'?JSON.stringify({scope}):undefined,headers:{Origin:origin,'Content-Type':'application/json'}
})
const reset=()=>{
  gate=new RefreshGate({storage:{get:k=>structuredClone(store.get(k)),put:(k,v)=>store.set(k,structuredClone(v)),setAlarm:t=>alarm=t}},env)
  env.REFRESH={idFromName:n=>n,get:()=>({fetch:url=>gate.fetch(new Request(url))})}
}
reset()
let dispatched=[],calls=0,stale=false,fail=false
globalThis.fetch=async (url,options)=>{
  if(url.startsWith(address+'/udsu-app/data/'))return Response.json({groups:[{scope:a},{scope:b}],teachers:[{scope:'faculty'}],checked:Date.now()-(stale?301000:20)})
  if(url==='https://api.github.com/app/installations/123/access_tokens'){
    const [head,payload,sig]=options.headers.Authorization.slice(7).split('.')
    assert(await crypto.subtle.verify('RSASSA-PKCS1-v1_5',keys.publicKey,Buffer.from(sig,'base64url'),Buffer.from(head+'.'+payload)))
    assert.equal(JSON.parse(Buffer.from(payload,'base64url')).iss,'42')
    assert.deepEqual(JSON.parse(options.body),{repositories:['udsu-app'],permissions:{actions:'write'}})
    return Response.json({token:'dummy'})
  }
  assert.equal(url,'https://api.github.com/repos/dev-nerei/udsu-app/actions/workflows/pages.yml/dispatches')
  assert.equal(options.headers.Authorization,'Bearer dummy')
  const body=JSON.parse(options.body)
  assert.equal(body.ref,'main')
  assert.equal(body.inputs.check_only,false)
  dispatched.push(body.inputs.check_scopes)
  calls++
  return new Response(null,{status:fail?403:204})
}
const send=(...args)=>handler.fetch(req(...args),env)
assert.equal((await send('manual','https://invalid.test')).status,403)
assert.equal((await send('manual',address,'OPTIONS')).status,204)
assert.equal((await send('manual',address,'GET')).status,405)
assert.equal((await send('bad')).status,404)
assert.equal((await (await send('auto')).json()).status,'recent')
assert.equal(calls,0)
const batch=await Promise.all(Array.from({length:50},()=>send('manual')))
assert(batch.every(r=>r.status===200))
assert.equal(calls,1)
reset()
assert.equal((await (await send('manual')).json()).status,'shared')
assert.equal(calls,1)
assert.equal(dispatched[0],a+':'+now)
now+=1000
assert.equal((await send('manual',address,'POST','bad')).status,400)
assert.equal((await send('manual',address,'POST','f'.repeat(24))).status,409)
assert.equal((await (await send('manual',address,'POST',b)).json()).status,'queued')
assert.equal(calls,1)
assert(alarm>now)
now=alarm
await gate.alarm()
assert.equal(calls,2)
assert(dispatched[1].includes(b+':'))
now+=91000
await handler.scheduled({},env)
assert(dispatched[2].includes('faculty:'))
now+=301000
reset()
stale=true
assert.equal((await (await send('auto')).json()).status,'queued')
assert.equal(calls,4)
store.clear()
fail=true
assert.equal((await send('manual')).status,503)
assert.equal(calls,5)
console.log('PASS signing, CORS, 50 concurrent requests, restart, separate scopes, alarm, faculty, expiry, failure')
