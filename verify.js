const assert = require('node:assert/strict')
const path = process.env.WEB_FIXTURES ? './build/fixtures/' : './public/data/'
const {groups, failed, schema, checked} = require(path + 'index.json')
assert.equal(schema, 1)
assert.ok(groups.length)
assert.equal(new Set(groups.map(g => g.id)).size,groups.length)
const ledger=require(path+'checks.json')
const times=Object.values(ledger.files).map(f=>f.at)
assert(times.every(at=>Number.isFinite(at)&&at>0&&at<=checked))
let pending = 0
for (const group of groups) {
  const block = require(path + group.hash + '.json')
  assert.equal(Object.keys(block.lessons).length,77)
  const files=ledger.scopes[group.scope]
  assert(files.length>0)
  assert.equal(group.checked,Math.min(...files.map(key=>ledger.files[key].at)))
  if (block.pending) pending++
  if (!process.env.WEB_FIXTURES) {
    for (const url of [block.source,...block.pdf]) assert.equal(new URL(url).origin,'https://f-mkpo.udsu.ru')
  }
}
if (process.env.WEB_FIXTURES) {
  assert.equal(groups.length,83)
  assert.equal(new Set(groups.map(g=>g.key)).size,77)
  assert.equal(pending,0)
  assert.equal(failed,0)
}
console.log({groups:groups.length,failed,pending})
const {teachers}=require(path+'index.json')
assert.ok(teachers.length>0)
for(const person of teachers){
  assert.equal(person.scope,'faculty')
  assert.equal(person.checked,Math.min(...times))
  const block=require(path+person.hash+'.json')
  assert.equal(Object.keys(block.lessons).length,77)
  assert.ok(Array.isArray(block.exams))
}
if(process.env.WEB_FIXTURES){
  const teacher=teachers.find(p=>p.name==='Иванов Александр Анатольевич')
  const agenda=require(path+teacher.hash+'.json')
  assert.equal(agenda.lessons['2026-12-16'].filter(x=>x.shared?.length).length,2)
  assert(agenda.exams.some(x=>x.date==='2026-12-26' && Object.keys(x.people).length))
}
console.log({teachers:teachers.length})

if (process.argv.includes('--seed') && !process.env.WEB_FIXTURES) {
  const fs=require('node:fs')
  const file='public/resources.js'
  const base=fs.readFileSync(file,'utf8').split('\nresources.directory=')[0].trimEnd()
  const directory={
    groups:groups.map(({hash,key,scope,checked,...entry})=>entry),
    teachers:require(path+'index.json').teachers.map(({id,name})=>({id,name}))
  }
  assert.ok(directory.teachers.length)
  fs.writeFileSync(file,base+'\nresources.directory='+JSON.stringify(directory)+'\n')
}

if (process.argv.includes('--ocr')) {
  const fs=require('node:fs')
  const {execFileSync}=require('node:child_process')
  const {createHash}=require('node:crypto')
  const verified=require('./session-2026-27.json')
  const dir=(process.env.WEB_FIXTURES || '../test-fixtures')+'/session/'
  const slots=data=>Object.entries(data).flatMap(([group,rows])=>rows.map(e=>
    [group,e.date,e.time,e.room,e.building,e.kind].join('|'))).sort()
  for (const prefix of ['014409-','014410-']){
    const file=dir+fs.readdirSync(dir).find(name=>name.startsWith(prefix))
    const digest=createHash('sha256').update(fs.readFileSync(file)).digest('hex')
    const result=execFileSync('sh',['build/install/udsu-web/bin/udsu-web'],{
      env:{...process.env,OMP_THREAD_LIMIT:'1',OCR_TEST_PDF:file},encoding:'utf8'
    })
    const actual=slots(JSON.parse(result))
    assert.deepEqual(actual,slots(verified[digest]))
    console.log(file,actual.length,'OCR slots matched')
  }
}
