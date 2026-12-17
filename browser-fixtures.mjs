import {createHash} from 'node:crypto'
import {mkdir,writeFile} from 'node:fs/promises'
import assert from 'node:assert/strict'
import {setTimeout as wait} from 'node:timers/promises'

assert.equal(process.env.MOBILE_TEST,'1')
const base='https://dev-nerei.github.io/udsu-app/data/'
const hash=value=>createHash('sha256').update(value).digest('hex').slice(0,24)
async function get(name){
  for(let n=0;;n++){
    try{
      const response=await fetch(base+name+'.json?v='+Date.now(),{signal:AbortSignal.timeout(15000)})
      if(!response.ok)throw Error('HTTP '+response.status)
      const bytes=Buffer.from(await response.arrayBuffer())
      if(name!=='index' && name!=='checks')assert.equal(hash(bytes),name)
      return bytes
    }catch(error){
      if(n===2)throw error
      await wait(800*(n+1))
    }
  }
}

const index=JSON.parse(await get('index'))
assert(index.schema===1 && index.checked>0 && index.groups.length && index.teachers.length)
const dir='public/data/'
await mkdir(dir,{recursive:true})
const entries=[...index.groups,...index.teachers]
const profiles=entries.filter(g=>g.key==='9:09.02.06:13'||g.name==='Иванов Александр Анатольевич')
assert(profiles.length>=2)
const files=[...new Set(profiles.map(g=>g.hash))]
assert(files.every(h=>/^[a-f0-9]{24}$/.test(h)))
const original=files.length
await Promise.all(Array.from({length:4},async()=>{
  while(files.length){
    const name=files.pop()
    await writeFile(dir+name+'.json',await get(name))
  }
}))
index.checked=Date.now()
for(const g of entries){
  g.checked=index.checked
  g.scope ||= g.name?'faculty':g.id
}
console.log('Browser fixtures verified:',original)
await writeFile(dir+'index.json',JSON.stringify(index))
