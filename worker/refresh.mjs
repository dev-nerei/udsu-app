const origin = 'https://dev-nerei.github.io'
const api = 'https://api.github.com/repos/dev-nerei/udsu-app/actions/workflows/pages.yml/dispatches'
const ttl = 300000
const headers = {
  'Access-Control-Allow-Origin': origin,
  'Access-Control-Allow-Methods': 'POST',
  'Access-Control-Allow-Headers': 'Content-Type',
  'Access-Control-Max-Age': '3600',
  'Cache-Control': 'no-store'
}
const reply = (data,status=200) => Response.json(data,{headers,status})

const base64url=bytes=>btoa(String.fromCharCode(...new Uint8Array(bytes))).replaceAll('+','-').replaceAll('/','_').replace(/=+$/,'')
const encode=data=>new TextEncoder().encode(data)
const githubHeaders=token=>({'User-Agent':'udsu-refresh','Accept':'application/vnd.github+json',
  'Content-Type':'application/json','Authorization':'Bearer '+token})
async function installationToken(secret) {
  const {id,installation,key}=JSON.parse(secret)
  if(!Number.isSafeInteger(id)||!Number.isSafeInteger(installation))throw Error('Invalid app configuration')
  const now=Math.floor(Date.now()/1000)
  const claims=[{alg:'RS256',typ:'JWT'},{iat:now-60,exp:now+300,iss:String(id)}]
  const unsigned=claims.map(o=>base64url(encode(JSON.stringify(o)))).join('.')
  const algorithm={name:'RSASSA-PKCS1-v1_5',hash:'SHA-256'}
  const signer=await crypto.subtle.importKey('pkcs8',Uint8Array.from(atob(key),c=>c.charCodeAt(0)),algorithm,false,['sign'])
  const jwt=unsigned+'.'+base64url(await crypto.subtle.sign(algorithm,signer,encode(unsigned)))
  const response=await fetch('https://api.github.com/app/installations/'+installation+'/access_tokens',{
    method:'POST',redirect:'manual',headers:githubHeaders(jwt),signal:AbortSignal.timeout(6000),
    body:JSON.stringify({repositories:['udsu-app'],permissions:{actions:'write'}})
  })
  if(!response.ok)throw Error('App authorization rejected')
  const {token}=await response.json()
  if(!token)throw Error('Missing installation token')
  return token
}

export default {
  async scheduled(event,env) {
    const gate=env.REFRESH.get(env.REFRESH.idFromName('college'))
    const res=await gate.fetch('https://internal/manual?scope=faculty')
    if(!res.ok)throw Error('Scheduled refresh unavailable')
  },
  async fetch(request,env) {
    const {pathname} = new URL(request.url)
    if(request.headers.get('Origin')!==origin) return new Response(null,{status:403})
    if(!['/auto','/manual'].includes(pathname)) return reply({},404)
    if(request.method==='OPTIONS') return new Response(null,{status:204,headers})
    if(request.method!=='POST' || request.headers.get('Content-Type')!=='application/json') return reply({},405)
    if(!env.GITHUB_APP) return reply({status:'unavailable'},503)
    if(Number(request.headers.get('Content-Length'))>128)return reply({},413)
    let scope
    try { scope=(await request.json()).scope }
    catch { return reply({},400) }
    if(scope===undefined)scope='faculty'
    if(typeof scope!=='string' || !/^(?:faculty|[a-f0-9]{24})$/.test(scope))return reply({},400)
    const gate=env.REFRESH.get(env.REFRESH.idFromName('college'))
    try { return await gate.fetch('https://internal'+pathname+'?scope='+scope) }
    catch { return reply({status:'unavailable'},503) }
  }
}

export class RefreshGate {
  constructor(ctx,env) {
    this.storage=ctx.storage
    this.env=env
    this.lock=Promise.resolve()
  }
  serialize(task){
    const next=this.lock.then(task)
    this.lock=next.catch(()=>{})
    return next
  }
  async fetch(request) {
    const url=new URL(request.url)
    try {return await this.serialize(()=>this.check(url.searchParams.get('scope'),url.pathname==='/manual'))}
    catch {return reply({status:'unavailable'},503)}
  }
  async snapshot(){
    if(!this.index || Date.now()-this.loaded>30000){
      const res=await fetch(origin+'/udsu-app/data/index.json?v='+Math.floor(Date.now()/30000),
        {signal:AbortSignal.timeout(6000),redirect:'manual'})
      if(!res.ok)throw Error('Index unavailable')
      this.index=await res.json()
      this.loaded=Date.now()
    }
    return this.index
  }
  async check(scope,manual){
    const now=Date.now()
    const state=await this.storage.get('batch-v2')||{sent:0,requests:{}}
    const shared=Math.max(state.requests[scope]||0,state.requests.faculty||0)
    if(shared && now-shared<ttl)return reply({status:'shared',at:shared})
    const index=await this.snapshot()
    const target=scope==='faculty'?index.teachers[0]:index.groups.find(g=>g.scope===scope)
    if(!target)return reply({status:'obsolete'},409)
    const at=target.checked||index.checked
    if(!manual && now-at<ttl)return reply({status:'recent',at})
    state.requests[scope]=now
    if(now-state.sent>=90000){
      await this.dispatch(state)
    }else{
      await this.storage.setAlarm(state.sent+90000)
      await this.storage.put('batch-v2',state)
    }
    return reply({status:'queued',at:now})
  }
  alarm(){
    return this.serialize(async()=>{
      const state=await this.storage.get('batch-v2')
      if(state && Object.values(state.requests).some(at=>at>state.sent))await this.dispatch(state)
    })
  }
  async dispatch(state){
    const now=Date.now()
    const active=Object.entries(state.requests).filter(([,at])=>now-at<ttl || at>state.sent)
    const scopes=active.map(([scope,at])=>scope+':'+at).join(',')
    const token=await installationToken(this.env.GITHUB_APP)
    const res=await fetch(api,{
      method:'POST',redirect:'manual',signal:AbortSignal.timeout(10000),
      headers:githubHeaders(token),
      body:JSON.stringify({ref:'main',inputs:{check_only:false,check_scopes:scopes}})
    })
    if(!res.ok)throw Error('Dispatch rejected')
    await this.storage.put('batch-v2',{sent:now,requests:Object.fromEntries(active)})
  }
}
