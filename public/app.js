'use strict'
const $ = s => document.querySelector(s)
const app = $('#app'), modal = $('dialog')
const source = 'https://f-mkpo.udsu.ru/class_times'
const text = s => String(s ?? '').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
const date = d => new Date(d+'T12:00:00Z')
const iso = d => d.toISOString().slice(0,10)
const shift = (d,n) => iso(new Date(+date(d)+n*86400000))
const monday = d => shift(d,-((date(d).getUTCDay()+6)%7))
const clock = () => new Date(Date.now()+4*3600000).toISOString()
const today = () => clock().slice(0,10)
const min = t => +t.split(':')[0]*60 + +t.split(':')[1]

const storageKey='udsu-app.v1'
let state
try { state=JSON.parse(localStorage.getItem(storageKey)) } catch {}
state ||= {}
state.lang ||= 'ru'
state.theme ||= matchMedia('(prefers-color-scheme: dark)').matches?'dark':'light'
state.style ||= [3,1,2][Number(state.layout)||0]
state.doubt ??= 0
state.shared ??= 3
state.histories ||= {}
state.unread ||= [false,false]
if (state.group) state[state.group.name?'teacher':'student']=state.group.id
let page=state.group?'main':'roles', tab=0, selected=[null,null], menu='', person, query='', subject='', alertKey='', toastTimer, running, last=0
let levels=[], people=[], historyTab=0, subjectList=[]
const isTeacher=()=>!!state.group?.name
const en=()=>state.lang==='en'
const tr=(a,b)=>en()?b:a
const translate=s=>en()?resources.translate[s]||s:s
const strings=()=>resources[state.lang]
const plurals={ru:new Intl.PluralRules('ru'),en:new Intl.PluralRules('en')}
const dateFormats=new Map()
function t(key,...args) {
  let s=strings()[key]??resources.ru[key]??key
  if (typeof s==='object') s=s[plurals[state.lang].select(args[0])]||s.other
  return s.replace(/%(?:(\d+)\$)?[sd]/g,(_,n)=>args[(n||1)-1]??'')
}
const ic=(k,size=20)=>{
  const [width,path]=resources.icons[k]
  return `<svg class="icon" aria-hidden="true" width="${size}" height="${size}" viewBox="0 0 24 24" stroke-width="${width}"><path d="${path}"/></svg>`
}
function stamp(time,full=true,seconds=false){
  const key=state.lang+full+seconds
  if(!dateFormats.has(key))dateFormats.set(key,new Intl.DateTimeFormat(state.lang,{
    timeZone:'Europe/Samara',...(full?{day:'numeric',month:'short'}:{}),hour:'2-digit',minute:'2-digit',second:seconds?'2-digit':undefined,hour12:false
  }))
  return dateFormats.get(key).format(time)
}
const fmt=d=>tr(+d.slice(-2)+' '+strings().months_g[+d.slice(5,7)-1],strings().months[+d.slice(5,7)-1]+' '+Number(d.slice(-2)))
const wait=n=>new Promise(resolve=>setTimeout(resolve,n))
const link=(url,body)=>`<a target="_blank" rel="noopener" href="${text(url)}">${body}</a>`
function save(){
  try {localStorage.setItem(storageKey,JSON.stringify(state))}
  catch {toast(tr('Не удалось сохранить данные на устройстве','Unable to save on this device'))}
}
function toast(msg){
  $('#toast').textContent=msg
  clearTimeout(toastTimer)
  toastTimer=setTimeout(()=>$('#toast').textContent='',2500)
}
const all=index=>[...(index?.groups||[]),...(index?.teachers||[])]
const entries=(data,i)=>i?data.exams:Object.entries(data.lessons).flatMap(([date,list])=>list.map(x=>({...x,date})))
const describe=x=>[fmt(x.date),x.time,en()?x.subjectEn||x.subject:x.subject,x.audience||x.teacher,x.room&&t('room')+' '+x.room,x.building&&t('building_n',x.building),x.state==='Cancel'?t('b_cancel'):'',x.note].filter(Boolean).join(' · ')
function diff(before,after,i){
  if (!before || i && (before.pending||after.pending)) return []
  const active=x=>i || x.date>=today() && x.date<shift(today(),14) && before.lessons[x.date] && after.lessons[x.date]
  const a=entries(before,i).filter(active), b=entries(after,i).filter(active)
  const changes=[]
  for(const x of a){
    const j=b.findIndex(y=>describe(y)===describe(x) && y.kind===x.kind && y.end===x.end)
    if(j>=0) b.splice(j,1)
    else changes.push('− '+describe(x))
  }
  return changes.concat(b.map(x=>'+ '+describe(x)))
}
async function request(path,fresh=false){
  const timeout=new AbortController()
  const timer=setTimeout(()=>timeout.abort(),14000)
  try {
    const suffix=fresh?'?v='+Date.now():path==='index'?'?v='+Math.floor(Date.now()/300000):''
    const res=await fetch('./data/'+path+'.json'+suffix,{cache:'no-store',signal:timeout.signal})
    if(!res.ok) throw Error('HTTP '+res.status)
    return await res.json()
  } finally {clearTimeout(timer)}
}
const validIndex=i=>i?.schema===1 && i.groups?.length && i.teachers?.length && Number.isFinite(i.checked)
async function snapshot(id,manual,choosing){
  if(checking)await checking
  for(let n=0;n<3;n++) {
    try {
      const cached=choosing && !n && validIndex(state.index) && Date.now()-(state.catalogChecked||0)<60000
      const index=cached ? state.index : await request('index',manual || n>0)
      if(!validIndex(index)) throw Error('Invalid catalog')
      if(index.checked < (state.index?.checked||0)) {
        if(n<2) throw Error('Older catalog')
        return {index:state.index,group:state.group,data:state.data,older:true}
      }
      const group=all(index).find(g=>g.id===id)
      if(!group) return {index}
      const data=group.hash===state.group?.hash && state.data ? state.data : await request(group.hash,n>0)
      if(!data?.lessons || !Array.isArray(data.exams)) throw Error('Invalid timetable')
      return {index,group,data,checkedAt:cached?state.catalogChecked:Date.now()}
    } catch(e) {
      if(n===2 || navigator.onLine===false) throw e
      await wait(300*(n+1))
    }
  }
}
function loading(on){
  document.querySelectorAll('[data-a="refresh"],[data-id],.pick-row,.choose').forEach(b=>{
    b.disabled=on
    b.classList.toggle('busy',on)
  })
}
const refreshUrl=document.querySelector('meta[name="college-refresh"]')?.content
let pendingCheck,startingCheck=false,nextCheck=0,nextPoll=0
const minutes5=300000, minutes30=1800000
function checkLabel(){
  if(startingCheck)return tr('Запрашиваем проверку…','Requesting a check…')
  if(pendingCheck)return tr('Ждём данные колледжа…','Waiting for college data…')
  return githubStamp()
}
function showCheck(){
  const label=$('.update small')
  if(label)label.textContent=checkLabel()
}
async function checkCollege(manual){
  if(!refreshUrl || startingCheck || !state.group || document.hidden)return
  if(pendingCheck){
    if(manual)toast(tr('Проверка уже идёт','Check already in progress'))
    return
  }
  if(!manual && (Date.now()<nextCheck || Date.now()-state.groupChecked<minutes5))return
  const scope=state.group.scope
  if(!scope)return
  startingCheck=scope
  nextCheck=Date.now()+minutes5
  showCheck()
  const controller=new AbortController()
  const timer=setTimeout(()=>controller.abort(),19000)
  try {
    const response=await fetch(refreshUrl+(manual?'/manual':'/auto'),{
      method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({scope}),
      credentials:'omit',cache:'no-store',signal:controller.signal
    })
    if(!response.ok)throw Error('Refresh service unavailable')
    const {status,at}=await response.json()
    if(scope!==state.group?.scope)return
    if(!['queued','shared','recent'].includes(status)||!Number.isFinite(at))throw Error('Bad check response')
    if(at<=state.groupChecked){
      if(manual)toast(tr('Недавно проверено · '+stamp(state.groupChecked),'Recently checked · '+stamp(state.groupChecked)))
      return
    }
    pendingCheck={at,manual,deadline:Date.now()+minutes5}
    nextPoll=Date.now()+15000
    if(manual)toast(tr('Проверяем сайт колледжа. Данные появятся автоматически','Checking the college website. Updates will appear automatically'))
  } catch {
    if(manual && scope===state.group?.scope)toast(tr('Проверка колледжа недоступна. Загружена публикация GitHub','College check unavailable. Using the GitHub publication'))
  } finally {
    clearTimeout(timer)
    if(startingCheck===scope)startingCheck=false
    showCheck()
  }
}
function checkComplete(changed){
  if(!pendingCheck || state.groupChecked<pendingCheck.at)return
  if(pendingCheck.manual)toast(changed?t('bn_upd'):tr('Колледж проверен. Изменений нет','College checked. No changes'))
  pendingCheck=null
  showCheck()
}
let nextAuto=0
function foregroundRefresh(resume=false){
  if(document.hidden || !state.group || running || modal.open || drag || navigator.onLine===false)return
  const now=Date.now()
  if(pendingCheck){
    if(now>pendingCheck.deadline){
      if(pendingCheck.manual)toast(tr('Проверка задерживается. Показаны сохранённые данные','Check delayed. Showing saved data'))
      pendingCheck=null
      showCheck()
    }else if(now>=nextPoll){
      nextPoll=now+20000
      sync(false,null,true)
      return
    }else return
  }
  if(resume || (now>=nextAuto && now-last>=60000)){
    nextAuto=now+60000
    const college=resume || now-state.groupChecked>=minutes30
    sync(false,null,!college)

  }
}
async function sync(manual=false,id=null,poll=false){
  if(running) {
    if(!id) return running
    await running
  }
  if(!id&&!manual&&!poll&&Date.now()-last<15000) return
  const started=Date.now()
  let repaint=true
  if(!poll)loading(true)
  running=(async()=>{
    try {
      const old=state.group
      const {index,group,data,older,checkedAt}=await snapshot(id||old?.id,manual||poll,!!id)
      if(manual) await wait(Math.max(0,550-Date.now()+started))
      if(older) {
        alertKey='older'
        return
      }
      const changed=group?.hash!==old?.hash
      const checked=group?.checked??index.checked
      if(group && group.scope!==old?.scope){
        startingCheck=false
        pendingCheck=null
        nextCheck=0
      }
      if(group){
        state.catalogChecked=checkedAt
        state.githubChecked=checkedAt
      }
      if(!id && group && !changed && !alertKey && index.checked===state.index.checked && checked===state.groupChecked && Date.now()-checked<3600000){
        last=Date.now()
        repaint=false
        const label=$('.update small')
        if(label)label.textContent=checkLabel()
        if(manual){save();if(!refreshUrl)toast(t('bn_no_ch'))}
        if(!poll)void checkCollege(manual)
        return
      }
      alertKey=''
      if(group){
        const same=group.id===old?.id
        if(!same){selected=[null,null];state.unread=[false,false]}
        const history=state.histories[group.id] ||= [[],[]]
        if(same && changed && state.index?.teachers) for(const i of [0,1]){
          const edits=diff(state.data,data,i)
          if(edits.length) {
            history[i].unshift({at:checked,edits})
            history[i].splice(20)
            state.unread[i]=true
          }
        }
        state.group=group
        state.data=data
        state[group.name?'teacher':'student']=group.id
        state.groupChecked=checked
        if(id) {modal.close();page='main';tab=0;menu='';window.scrollTo(0,0)}
      } else if(old||id) {
        alertKey='missing'
        if(id){
          modal.close()
          toast(tr('Список изменился. Выберите заново','List changed. Please select again'))
        }
      }
      state.index=index
      save()
      last=Date.now()
      if(group){
        checkComplete(changed)
        if(!poll)void checkCollege(manual)
        if(manual && (!refreshUrl || changed))toast(t(changed?'bn_upd':'bn_no_ch'))
      }
    } catch(e) {
      alertKey='network'
      if(id || modal.open) {modal.close(); toast(tr('Не удалось загрузить. Повторите попытку','Could not load. Please try again'))}
      console.warn('Schedule refresh:',e.message)
    } finally {
      running=null
      loading(false)
      if(repaint && (page!=='directory' || !$('#search'))) render(id?1:0)
    }
  })()
  return running
}
function notice(){
  let msg=''
  if(alertKey==='missing') msg=t('bn_pick_again')
  if(alertKey==='older') msg=tr('На устройстве есть более свежая копия','The saved copy is newer')
  if(alertKey==='network') msg=tr('Нет связи с расписанием','Cannot reach the timetable')+(state.data?' · '+t('bn_saved',stamp(state.groupChecked||state.index.checked)):'')
  if(!msg && state.groupChecked && Date.now()-state.groupChecked>3600000) msg=tr('Последняя проверка сайта колледжа','College website last checked')+' · '+stamp(state.groupChecked)
  return msg?`<div class="notice">${msg} · ${link(source,tr('Сайт колледжа','College website'))}</div>`:''
}
const segment=(key,values,active)=>`<div class="segment"><i style="width:calc((100% - 8px) / ${values.length});transform:translateX(${100*active}%)"></i>${values.map((v,i)=>`<button data-set="${key}" data-i="${i}" aria-pressed="${i===active}">${v}</button>`).join('')}</div>`
const language=()=>segment('lang',['Русский','English'],Number(en()))
const back=title=>`<div class="back-title"><button class="round back" data-a="back" aria-label="${t('back')}">${ic('CHEVRON_LEFT',20)}</button>${title}</div>`
const facultyTitle=()=>tr('Преподаватели','Faculty')
const subjectTitle=()=>tr('Дисциплины','Subjects')
function roles(){
  const lastTeacher=state.index?.teachers?.find(g=>g.id===state.teacher)
  return `<div class="profile">${state.group?back(t('settings')):''}<section>
    ${language()}<h1>${tr('Кто вы?','Who are you?')}</h1>
    <p>${tr('Роль можно изменить в настройках','You can change your role in Settings')}</p>
    ${[0,1].map(i=>`<button class="role glass" data-a="${i?'teachers':'student'}">${ic(i?'BOOK':'CAP',28)}
      <span><b>${i?tr('Преподаватель','Teacher'):tr('Студент','Student')}</b>
      <small>${i?text(lastTeacher?.name)||tr('Поиск по ФИО','Find by name'):tr('Расписание группы','Group timetable')}</small></span>${ic('CHEVRON_RIGHT',17)}</button>`).join('')}
  </section></div>`
}
function welcome(){
  return `<div class="welcome">${back(tr('Кто вы?','Who are you?'))}
  <section><h1>${t('ob_title')}</h1><p>${t('ob_text')}</p></section>
  <div class="actions"><small>${t('ob_lang')}</small>${language()}${notice()}
  <button class="primary" data-a="pick">${t('ob_btn')}</button></div></div>`
}
function sheet(title,body,canBack=false){
  modal.innerHTML=`<div class="handle"></div><div class="sheethead">${canBack?`<button class="round" data-a="levelback" aria-label="${t('back')}">${ic('CHEVRON_LEFT')}</button>`:'<span></span>'}
  <h2>${title}</h2><button class="round" data-a="close" aria-label="${t('close')}">${ic('CLOSE',17)}</button></div><div class="sheetbody">${body}</div>`
  if(!modal.open)modal.showModal()
  modal.scrollTop=0
}
function dept(g){
  return text((g.title||g.dep).split(', ').map(translate).join(', '))
}
function section(g){
  const [kind,n]=(g.section||'').split('-')
  return kind==='shift'?t('sec_shift',n):kind==='grade'?t('sec_grade9')+(+n?' · '+t('sec_building',n):''):t('sec_other')
}
const course=g=>(g.course?t('year_n',g.course):t('year_unknown'))+(g.base?', '+t(g.base==='After9'?'after9':'after11'):'')
const sub=g=>g.label?t('sub_n',g.label):t('whole_group')
const levelKey=(g,n)=>[g.dep,[g.spec,g.course,g.base].join('|'),g.code,g.id][n]
const catalog=()=>state.index?.teachers?.length ? state.index : resources.directory
let checking, directoryChecked=0
function checkDirectory(){
  if(checking || running || Date.now()-Math.max(last,directoryChecked)<300000)return
  checking=request('index').then(index=>{
    if(!validIndex(index) || index.checked<(state.index?.checked||0))return
    directoryChecked=Date.now()
    const before=catalog()
    if(index.checked===before.checked)return
    state.index=index
    state.catalogChecked=directoryChecked
    save()
    const differs=(items,old)=>items.length!==old.length || items.some((g,i)=>g.id!==old[i].id)
    if(page==='directory' && differs(index.teachers,before.teachers))search()
    if(modal.open && levels.length===1 && levels[0].level===0 && $('.pick-row') && differs(index.groups,before.groups))picker()
  }).catch(()=>{}).finally(()=>{checking=null})
}
function picker(level=0){
  let list=catalog().groups
  checkDirectory()
  for(let n=0;n<level;n++) list=list.filter(g=>levelKey(g,n)===levelKey(state.group,n))
  levels=[]
  pickStep(list.length?level:0,list.length?list:catalog().groups)
}
function pickStep(level,list,skip=false){
  const groups=new Map()
  for(const g of list){
    const k=levelKey(g,level)
    if(!groups.has(k))groups.set(k,[])
    groups.get(k).push(g)
  }
  if(skip && groups.size===1) {
    if(level===3)return sync(false,list[0].id)
    return pickStep(level+1,list,true)
  }
  people=[...groups.values()]
  levels.push({level,list})
  let lastSection
  const body=people.map((items,i)=>{
    const g=items[0]
    const names=[dept(g),text(translate(g.spec)),text(g.code),text(sub(g))]
    const hint=['',course(g),items.length===1?sub(g):t('subs_count',items.length),g.group][level]
    const heading=level===0 && lastSection!==g.section?`<h4>${section(g)}</h4>`:''
    lastSection=g.section
    return heading+`<button data-pick="${i}" class="pick-row glass"><span>${names[level]}${hint?'<small>'+text(hint)+'</small>':''}</span>${ic(items.some(x=>x.id===state.group?.id)?'CHECK':'CHEVRON_RIGHT',17)}</button>`
  }).join('')
  sheet(t('lvl'+level),body,levels.length>1)
}
function choose(i){
  const {level}=levels.at(-1)
  if(level===3)return sync(false,people[i][0].id)
  return pickStep(level+1,people[i],true)
}
let rosterObserver, rosterTop=0
function bindRoster(){
  const list=$('.results'), handle=$('.thumb')
  let range=0, travel=0, start=null, frame=0, fade
  function reveal(){
    clearTimeout(fade)
    handle.classList.add('active')
    if(!start)fade=setTimeout(()=>handle.classList.remove('active'),850)
  }
  function update(){
    frame=0
    const y=Math.max(0,Math.min(list.scrollTop,range))
    handle.style.transform='translateY('+(range?travel*y/range:0)+'px)'
    if(start){
      const box=list.getBoundingClientRect()
      const row=document.elementFromPoint(box.left+40,box.top+2)?.closest('[data-person]')
      handle.firstElementChild.textContent=row?.querySelector('b')?.textContent[0]||''
    }
  }
  function measure(){
    const h=list.clientHeight
    range=Math.max(0,list.scrollHeight-h)
    const size=Math.max(44,Math.min(92,h*.14))
    travel=h-size-2*parseFloat(getComputedStyle(handle).top)
    handle.hidden=!range || travel<=0
    handle.style.height=size+'px'
    update()
  }
  rosterObserver=new ResizeObserver(measure)
  rosterObserver.observe(list)
  list.addEventListener('scroll',()=>{
    reveal()
    if(!frame)frame=requestAnimationFrame(update)
  },{passive:true})
  handle.onpointerdown=e=>{
    if(!e.isPrimary || e.button!==0)return
    e.preventDefault()
    handle.setPointerCapture(e.pointerId)
    start={y:e.clientY,top:list.scrollTop,id:e.pointerId}
    reveal()
    handle.classList.add('held')
    update()
  }
  handle.onpointermove=e=>{
    if(start?.id===e.pointerId && travel>0)list.scrollTop=start.top+(e.clientY-start.y)*range/travel
  }
  handle.onlostpointercapture=()=>{
    start=null
    handle.classList.remove('held')
    reveal()
  }
  return measure
}
let measureRoster
function directory(){
  return `<div class="directory">${back(facultyTitle())}<label class="glass search">${ic('SEARCH')}<input type="search" id="search" maxlength="96" placeholder="${tr('Фамилия, имя, отчество','Search by name')}" value="${text(query)}"></label><div class="roster"><div class="glass results"></div><div class="thumb" aria-hidden="true" hidden><b></b></div></div></div>`
}
function search(){
  const norm=s=>s.toLowerCase().replaceAll('ё','е').replaceAll('.',' ').trim()
  const matches=q=>catalog().teachers.filter(g=>{
    const parts=norm(g.name).split(/\s+/)
    const compact=parts[0]+parts.slice(1).map(s=>s[0]).join('')
    return q.split(/\s+/).every(w=>parts.some(p=>p.includes(w))) || compact.startsWith(q.replaceAll(' ','')) || parts.join('').includes(q.replaceAll(' ',''))
  })
  let found=query?matches(norm(query)):catalog().teachers
  if(!found.length)found=matches(norm(query).replace(/[a-z]/g,k=>'йцукенгшщзхъфывапролджэячсмитьбю'["qwertyuiop[]asdfghjkl;'zxcvbnm,.".indexOf(k)]))
  $('.results').innerHTML=found.map((g,i)=>{
    const [first,...rest]=g.name.split(' ')
    return `<button data-person="${g.id}"><em>${!query && found[i-1]?.name[0]!==first[0]?text(first[0]):''}</em><span><b>${text(first)}</b><small>${text(rest.join(' '))}</small></span>${ic('CHEVRON_RIGHT',14)}</button>`
  }).join('') || `<p>${tr('Совпадений нет','No matches')}</p>`
  $('.results').scrollTop=rosterTop
  measureRoster()
}
function details(){
  const info=resources.faculty[person.name]||{}
  const labels={week:tr('Занятия','Classes'),exam:tr('Только в расписании сессии','Exam schedule only'),joint:tr('Сессия с несколькими преподавателями','Joint examinations')}
  return `${back(facultyTitle())}<h2>${text(person.name)}</h2>${Object.entries(info).map(([k,items])=>`<h4>${labels[k]||tr('Требует проверки','Needs verification')}</h4><div class="glass">${items.map(s=>`<div class="item">${text(translate(s))}</div>`).join('')}</div>`).join('')||`<p>${tr('В справочнике нет подтверждённых дисциплин','No confirmed subjects in the directory')}</p>`}
  ${notice()}<button class="primary choose" data-id="${person.id}">${tr('Выбрать преподавателя','Select teacher')}</button>`
}

const colors=['FFD60A','7B4DFF','FF3B30','3CAD70','9BE31B','2855D9','38BDF8','FF8A38','E44893',null]
const colorNames=['yellow','violet','red','green','lime','blue','sky_blue','orange','pink','none']
const wave='<span class="wave"><i></i><i></i><i></i></span>'
function refresh(){
  return `<button class="round refresh" data-a="refresh" aria-label="${t('refresh_aria')}">${ic('REFRESH')}${wave}</button>`
}
const duration=m=>m<60?t('dur_min',m):m%60?t('dur_hm',Math.floor(m/60),m%60):t('dur_h',m/60)
function noteText(s){
  if(!s)return ''
  return text(s.split(' · ').map(v=>{
    if(v==='Лекция')return t('c_lek')
    if(v==='Практика')return t('c_prak')
    return en()?v.replace(/^с /,'from ').replace(/^пара только /,'only on ').replace(/ не будет$/,' cancelled'):v
  }).map(v=>t('comment',v)).join('\n'))
}
function card(x,day,preview=false,soon=true){
  const exam=!!x.kind, classic=state.style===3
  const kind={Exam:'session_exam',Consultation:'session_consultation',QualifyingExam:'session_qualifying_exam',QualifyingConsultation:'session_qualifying_consultation',Other:'session_tab'}
  const title=exam?t(kind[x.kind]||'session_tab'):t('pair_n',x.number||'')
  const cancelled=x.state==='Cancel', dim=x.state==='Dim', shared=x.shared?.length && !cancelled && !dim, doubt=x.state==='Doubt'
  const now=min(clock().slice(11,16)), start=x.time?min(x.time):null, end=x.end?min(x.end):null
  const live=day===today() && !cancelled && !dim && start!==null && !preview
  const ongoing=live && end && now>=start && now<end
  const past=live && end && now>=end
  const timing=preview?t('b_in',15):ongoing?t('b_now',end-now):live && soon && start>now && start-now<=180?t('b_in',start-now):''
  const pill=s=>s?`<span class="badge">${text(s)}</span>`:''
  const status=cancelled?t('b_cancel'):dim?t('b_from',x.from||''):doubt?t('b_doubt'):x.state==='Mark'&&!shared?t('b_mark'):''
  const half=x.half?t(x.half==='Top'?'b_top':'b_bottom'):''
  const who=x.people || (x.teacher?{[x.teacher]:x.fullName||x.teacher}:{})
  let audience=x.audience||''
  if(exam && audience)audience=audience.split('\n').map(s=>tr('Группа ','Group ')+s).join('\n')
  if(en()) audience=audience.replace(/Группы/g,'Groups').replace(/Группа/g,'Group').replace(/(\d) курс/g,'Year $1').split('\n').map(l=>l.split(' · ').map(translate).join(' · ')).join('\n')
  const sharedList=shared && !audience?`<div class="together"><b>${t('shared_class')}</b>${x.shared.map((g,i)=>{
    const label=translate(g.spec)+' · '+g.code+(!g.subgroup || g.code.endsWith('-'+g.subgroup)?'':' ('+g.subgroup+')')
    return '<small>'+text(i<x.confirmed?label:t('shared_match',label))+'</small>'
  }).join('')}</div>`:''
  const subjectName=(en()?x.subjectEn:null)||x.subject||t('no_subject')
  const parts=subjectName.match(/^(.+?)\s+(в профессиональной деятельности|for professional use|(?:in|for) professional activity)$/i)
  const heading=parts?`${text(parts[1])} <span class="subject-subtitle">${text(parts[2])}</span>`:text(subjectName)
  const details=`<div class="info">${classic?pill(timing):''}${pill(status)}${pill(half)}
  <h3>${heading}</h3>
  ${x.sourceDate?'<p>'+text(t('session_source_date',x.sourceDate))+'</p>':''}
  ${audience?`<button class="audience" data-a="audience">${text(audience)}</button>`:''}
  ${Object.entries(who).map(([name,full])=>`<button class="teacher" data-full="${text(full)}" ${preview?'disabled':''}>${text(name)}</button>`).join('')}
  ${sharedList}${x.note?`<div class="comment">${noteText(x.note)}</div>`:''}
  ${ongoing?`<div class="progress"><div style="width:${100*(now-start)/(end-start)}%"></div></div>`:''}</div>`
  const word=x.namedRoom||x.room==='Спортзал'
  const place=x.room||x.building?`<div class="place">${x.room?`<div>${word?'':'<small>'+t('room')+'</small>'}<strong class="${word?'word':''}">${x.room==='Спортзал'?t('gym'):text(x.room)}</strong></div>`:''}
  ${x.building?'<small>'+text(t('building_n',x.building))+'</small>':''}</div>`:''
  const times=`<div class="times">${!exam?'<b>'+title+'</b>':''}<small>${x.time?t('start'):t('session_no_time')}</small>${text(x.time)}${!exam?'<small>'+t('end')+'</small>'+text(x.end):''}</div>`
  const band=`<div class="band"><div><strong>${state.style===2?ic('CLOCK',18):''}${text(x.time)||t('session_no_time')}${exam?'':' – '+text(x.end)}</strong>${timing?pill(timing):''}</div>${place}</div>`
  const center=`<div class="details"><b class="type">${state.style===2?ic('CAP',18):''}${title}</b>${details}</div>`
  const highlightDoubt=doubt && colors[state.doubt]
  const highlightShared=shared && colors[state.shared]
  const tone=highlightDoubt?state.doubt:highlightShared?state.shared:0
  const mark=highlightDoubt?'doubt':highlightShared?'shared':x.state==='Mark'&&!shared?'mark':''
  const neutralDoubt=doubt && !highlightDoubt?'plain-doubt':''
  const color=/^#?[\da-f]{6}$/i.test(x.color)?'#'+x.color.replace('#',''):'var(--accent)'
  return `<article class="glass s${state.style} ${cancelled?'cancel':''} ${past||dim?'dim':''} ${mark} ${neutralDoubt} ${ongoing?'now':''}" style="--tone:#${colors[tone]};--tint:#${colors[tone]}29;--inktone:${[0,4,6,7].includes(tone)?'#162113':'white'};--mark:${color}">
  ${classic?(exam?'<b class="type">'+title+'</b>':'')+`<div class="classic${/\S{13}/.test(subjectName)?' long':''}">${times}${details}${place}</div>`:state.style===1?band+center:center+band}</article>`
}
function dayCards(day){
  const data=state.data, exams=tab===1
  const list=exams?data.exams.filter(x=>x.date===day):data.lessons[day]||[]
  const actual=list.filter(x=>!['Cancel','Dim'].includes(x.state))
  const n=Math.round((date(day)-date(today()))/86400000)
  const rel=n===0?t('rel_today'):n===1?t('rel_tomorrow'):n===2?t('rel_after'):n===-1?t('rel_yesterday'):n>2?t('rel_in',n):t('rel_ago',-n)
  const totals=list.length?`<div><b>${actual.length?t(exams?'session_events':'pairs',actual.length):t('cancelled')}</b>
    ${!exams&&actual.length?'<small>'+text(actual[0].time)+' – '+text(actual.at(-1).end)+'</small>':''}</div>`:''
  const soon=actual.find(x=>x.time && min(x.time)>min(clock().slice(11,16)))
  let prev=null
  const animate=body=>`<div class="entry">${body}</div>`
  const cards=list.map(x=>{
    let gap=''
    if(!exams && prev?.end){
      const dur=min(x.time)-min(prev.end)
      const same=x.number===prev.number, windowGap=x.number>prev.number+1
      if(!isTeacher() || dur>0) gap=animate(`<div class="gap ${windowGap?'window':''}">${same?t('g_or'):t(windowGap?'g_win':'g_break',duration(Math.max(0,dur)))}</div>`)
    }
    if(!exams && (!isTeacher() || actual.includes(x) && (!prev || min(x.end)>min(prev.end))))prev=x
    return gap+animate(card(x,day,false,x===soon))
  }).join('')
  const empty=exams && data.pending?t('session_unpublished'):t(exams?'session_free_day':'no_pairs')
  const hint=exams && data.pending?'':t(exams?'session_free_day_text':'no_pairs_text')
  const holiday=!exams && (day>='2026-12-29'&&day<='2027-01-10'?t('hol_new_year_break'):state.group.course===1&&monday(day)==='2026-12-21'?t('hol_winter_session'):'')
  return `<div class="dayhead"><div><h2>${strings().days[(date(day).getUTCDay()+6)%7]}</h2><p>${fmt(day)} · <span class="${n===0?'accent':''}">${rel}</span></p></div>${totals}</div>
    ${holiday?`<div class="glass holiday">${ic('SNOWFLAKE')}${holiday}</div>`:''}
    <div class="cards ${exams?'exam':''}">${cards||animate(`<div class="glass empty"><h2>${empty}</h2><p>${hint}</p></div>`)}</div>`
}
const lessonWeeks=new WeakMap()
const weekStart='2026-12-21'
function options(){
  if(tab===1){
    const dates=state.data.exams.map(x=>x.date)
    const weeks=[...new Set([weekStart,...dates.map(monday)])].sort()
    const first=monday(today())===weekStart && date(today()).getUTCDay()?today():dates.find(d=>d>=today())||(dates.at(-1)>=weekStart?dates.at(-1):weekStart)
    return {first,weeks,count:m=>dates.includes(shift(m,6))?7:6}
  }
  const lessons=state.data.lessons
  if(!lessonWeeks.has(lessons))lessonWeeks.set(lessons,Object.keys(lessons).filter(d=>date(d).getUTCDay()===1))
  const weeks=lessonWeeks.get(lessons)
  const count=m=>state.group.course===1 && m===weekStart || m>='2026-12-28' && m<='2027-01-04'?7:6
  const first=date(today()).getUTCDay()||count(monday(today()))===7?today():shift(today(),1)
  return {first:weeks.includes(monday(first))?first:weeks[0],weeks,count}
}
function weekText(first,last){
  const a=+first.slice(-2),b=+last.slice(-2)
  const m=strings().months_g[+first.slice(5,7)-1],n=strings().months_g[+last.slice(5,7)-1]
  return en()?m+' '+a+' – '+(m===n?'':n+' ')+b:a+(m===n?'':' '+m)+' – '+b+' '+n
}
function calendar(){
  const {first,weeks,count}=options()
  if(!selected[tab] || !weeks.includes(monday(selected[tab])))selected[tab]=first
  const day=selected[tab], mon=monday(day), days=count(mon), pos=weeks.indexOf(mon)
  const offset=Math.round((date(mon)-date(monday(first)))/604800000)
  const parity=mon>='2026-08-31'&&mon<='2027-02-22'?t((date(mon)-date('2026-08-31'))/604800000%2?'week_denominator':'week_numerator'):''
  const hint=tab?'':[parity,offset?t(offset>0?'wk_fwd':'wk_back',Math.abs(offset)):''].filter(Boolean).join(' · ')
  const group=state.group, data=state.data
  const line=isTeacher()?group.name.split(' ').map((s,i)=>i?s[0]+'.':s).join(' ')+tr(' · преподаватель',' · teacher'):(group.code||group.group)+' · '+sub(group).toLowerCase()
  const dates=Array.from({length:days},(_,n)=>shift(mon,n))
  const pdf=data.pdf.filter(url=>url.startsWith('https://f-mkpo.udsu.ru/'))
  const ocr=tab && data.ocr ? '<p class="notice">'+t('session_ocr')+'</p>' : ''
  const status=tab && data.pending?`<p class="notice">${t('session_unpublished')} ${link(source,tr('Проверить оригинал','View source'))}</p>`:''
  return `<header><img src="./logo_${state.theme==='dark'?'white':'teal'}.png" width="50" height="50" alt="${t('logo_aria')}"><div><h1>${t(tab?'session_tab':'schedule')}</h1><p>${text(line)}</p></div>${refresh()}</header>
  ${notice()}${status}${ocr}<section class="week glass">
  <div class="range"><button data-week="-1" aria-label="${t('prev_week')}" ${pos===0?'disabled':''}>${ic('CHEVRON_LEFT')}</button>
  <button data-a="today">${weekText(mon,dates.at(-1))}${hint?'<small>'+hint+'</small>':''}</button>
  <button data-week="1" aria-label="${t('next_week')}" ${pos===weeks.length-1?'disabled':''}>${ic('CHEVRON_RIGHT')}</button></div>
  <div class="days"><div style="--count:${days}"><i class="${day===today()?'current':''}" style="transform:translateX(${100*dates.indexOf(day)}%)"></i>
  ${dates.map((d,i)=>`<button data-day="${d}" aria-pressed="${d===day}" class="${d===today()?'current':d<today()?'old':''}"><small>${strings().days_short[i]}</small>${+d.slice(-2)}</button>`).join('')}</div></div></section>
  <div id="day">${dayCards(day)}</div>
  <footer><button data-a="history" class="${state.unread.some(Boolean)?'unread':''}">${ic('HISTORY',18)}${t('history')}</button>
  ${tab?pdf.map((url,i)=>link(url,ic('DOCUMENT',18)+t('session_pdf')+(pdf.length>1?' '+(i+1):''))).join(''):''}
  <small>${link(source,t(tab?'session_updated':'updated_at',stamp(state.groupChecked||state.index.checked)))}</small></footer>`
}

function githubStamp(){
  const time=state.githubChecked
  if(!time)return tr('Проверить публикацию GitHub','Check GitHub publication')
  const sameDay=new Date(time+4*3600000).toISOString().slice(0,10)===today()
  return t('last_upd',stamp(time,!sameDay,true))
}
function settings(){
  const g=state.group
  const row=(icon,title,sub,action,color='teal',right='')=>`<button class="item" ${action}><i class="${color}">${ic(icon,19)}</i><span>${title}${sub?'<small>'+sub+'</small>':''}</span>${right||ic('CHEVRON_RIGHT',15)}</button>`
  const option=(key,icon,title,value,body,shade='teal')=>row(icon,title,'',`data-menu="${key}"`,shade,`<em>${value}</em>${ic('UP_DOWN',14)}`)+(key===menu?`<div class="expanded">${body}</div>`:'')
  const colorChoice=key=>{
    const i=state[key]
    const dot=n=>colors[n]?`<i class="dot" style="background:#${colors[n]}"></i>`:'<svg class="icon off" width="17" height="17" viewBox="0 0 24 24" stroke-width="2" aria-hidden="true"><path d="M4 16a2 2 0 0 1 0-3L14 3a2 2 0 0 1 3 0l4 4a2 2 0 0 1 0 3L11 20H8zM8 9l8 6.5M10 20h11"/></svg>'
    const name=n=>t('color_'+colorNames[n])
    const opts=menu!==key?'':colors.map((c,n)=>`<button data-set="${key}" data-i="${n}" aria-pressed="${i===n}">${dot(n)}${name(n)}${i===n?ic('CHECK',15):''}</button>`).join('')
    return option(key,key==='doubt'?'DASHED':'PEOPLE',t(key==='doubt'?'dq_color':'shared_color'),dot(i)+(colors[i]?name(i):t("color_none_short")),opts,key==='doubt'?'orange':'teal')
  }
  const styles=[1,2,3].map(n=>t('style_number',n))
  const preview=menu==='style' && card({time:'09:50',end:'11:20',number:2,subject:t('sample_subject'),teacher:t('sample_teacher'),room:'118',building:'4'},today(),true)
  const rows=isTeacher()?'':`<h4>${t('schedule_for')}</h4><div class="glass">
    ${[dept(g),text(translate(g.spec)),text(g.code||g.group),text(sub(g))].map((v,i)=>row(['BUILDING','CAP','PEOPLE','HASH'][i],v,[section(g),course(g),'',''][i],`data-level="${i}" aria-label="${t('lvl'+i)}"`)).join('')}</div>`
  return `<h1 class="settings">${t('settings')}</h1>
    <h4>${tr('Профиль','Profile')}</h4><section class="glass">
    ${row('PEOPLE',isTeacher()?tr('Преподаватель','Teacher'):tr('Студент','Student'),'','data-a="roles"')}
    ${isTeacher()?row('CAP',text(g.name),'','data-a="teachers"','blue'):''}</section>${rows}
    <h4>${t('appearance')}</h4><section class="glass">
    <div class="themes">${segment('theme',[t('light'),t('dark')],Number(state.theme==='dark'))}</div>
    ${option('lang','GLOBE',t('language'),en()?'English':'Русский',language(),'blue')}
    ${option('style','CARDS',t('schedule_style'),styles[state.style-1],segment('style',styles,state.style-1)+preview+'<p>'+t('style_explanation')+'</p>')}
    ${colorChoice('doubt')}${colorChoice('shared')}</section>
    <p class="foot">${t('dq_foot')}</p>
    <h4>${t('updates')}</h4><section class="glass">
    <button class="item update" data-a="refresh"><i class="teal">${ic('REFRESH',19)}${wave}</i>
      <span>${t('update_now')}<small>${checkLabel()}</small></span></button></section>
    ${alertKey?notice():""}<p class="foot"><span class="source-check">${link(source,t('college_check',stamp(state.groupChecked||state.index.checked)))}</span>${refreshUrl?tr('Проверяем расписание и сессию при открытии и по кнопке. Результат проверки общих файлов действует 5 минут.','Classes and exams are checked on opening and by request. Checks of the same files are shared for 5 minutes.'):t('foot_off')}</p>
    <h4>${t('about_app')}</h4><section class="glass"><a class="item author" aria-label="${t('author')} dev-nerei · GitHub" href="https://github.com/dev-nerei" target="_blank" rel="noopener"><i class="grey">${resources.githubMark}</i><span>${t('author')}<small>dev-nerei</small></span>${ic('EXTERNAL',16)}</a></section>`
}
function subjects(){
  const {first,weeks}=options()
  const mon=monday(selected[0]||first)
  const classes=entries(state.data,0).filter(x=>monday(x.date)===mon && !['Cancel','Dim'].includes(x.state))
  subjectList=[...new Set(classes.map(x=>x.subject))].sort((a,b)=>a.localeCompare(b,state.lang))
  const name=s=>text((en()?classes.find(x=>x.subject===s)?.subjectEn:null)||s)
  return `${subject?back(subjectTitle()):''}<h2>${subject?name(subject):subjectTitle()}</h2>
  <div class="range glass"><button data-week="-1" ${mon===weeks[0]?'disabled':''}>${ic('CHEVRON_LEFT')}</button>${weekText(mon,shift(mon,5))}<button data-week="1" ${mon===weeks.at(-1)?'disabled':''}>${ic('CHEVRON_RIGHT')}</button></div>
  ${subject?classes.filter(x=>x.subject===subject).map(x=>`<h4>${fmt(x.date)}</h4>${card(x,x.date)}`).join(''):subjectList.map((s,i)=>`<button class="pick-row glass" data-subject="${i}"><span>${name(s)}<small>${t('pairs',classes.filter(x=>x.subject===s).length)}</small></span>${ic('CHEVRON_RIGHT',16)}</button>`).join('') || '<p>'+tr('На этой неделе занятий не найдено','No classes found this week')+'</p>'}`
}
function history(){
  const rows=(state.histories[state.group.id]||[[],[]]).flatMap((list,i)=>historyTab===0||historyTab===i+1?list.map(x=>({...x,i})):[]).sort((a,b)=>b.at-a.at)
  sheet(t('history'),segment('history',[t('history_all'),t('history_classes'),t('session_tab')],historyTab)+
    (rows.map(h=>`<h4>${stamp(h.at)} · ${t(h.i?'session_tab':'history_classes')}</h4><section class="glass">${h.edits.map(e=>'<div class="item">'+text(e)+'</div>').join('')}</section>`).join('')||`<div class="empty"><h3>${t('history_empty')}</h3><p>${t('history_hint')}</p></div>`))
  state.unread=[false,false]
  $('[data-a="history"]')?.classList.remove('unread')
  save()
}
const reduced=()=>matchMedia('(prefers-reduced-motion: reduce)').matches
function animateCards(dir){
  const day=$('#day')
  if(!day)return
  day.getAnimations().forEach(a=>a.cancel())
  day.animate([{opacity:.55,transform:`translateX(${dir*24}px)`},{opacity:1,transform:'none'}],{duration:230,easing:'cubic-bezier(.22,.61,.36,1)'})
}
function render(dir=0,slideDay=false){
  const pos=$('.days i')?.style.transform
  const previous=$('nav i')?.style.transform
  const oldSegment=[...app.querySelectorAll('.segment i')].map(i=>i.style.transform)
  const dark=state.theme==='dark'
  document.documentElement.style.setProperty("--share",colors[state.shared]?"#"+colors[state.shared]:"var(--fill)")
  document.documentElement.style.setProperty("--shareInk",!colors[state.shared]?"var(--ink)":[0,4,6,7].includes(state.shared)?"#162113":"white")
  document.documentElement.classList.toggle('dark',dark)
  if(document.documentElement.lang!==state.lang)document.documentElement.lang=state.lang
  const theme=$('meta[name="theme-color"]'), tint=dark?'#03100e':'#e4f1ed'
  if(theme.content!==tint)theme.content=tint
  const pages={roles,welcome,directory,details,main:tab===2?settings:tab===3?subjects:calendar}
  if(app.className!=='page-'+page)app.className='page-'+page
  app.innerHTML=pages[page]()
  rosterObserver?.disconnect()
  rosterObserver=measureRoster=null
  if(page==='directory'){
    measureRoster=bindRoster()
    search()
  }
  const tabs=isTeacher()?[0,3,1,2]:[0,1,2]
  const nav=$('nav')
  const layout=page==='main'?state.lang+tabs.length:''
  if(nav.dataset.layout!==layout){
    nav.dataset.layout=layout
    nav.style.setProperty('--count',tabs.length)
    nav.setAttribute('aria-label',t('tabs_aria'))
    nav.innerHTML=page==='main'?`<i style="transform:translateX(${100*tabs.indexOf(tab)}%)"></i>`+tabs.map(i=>`<button data-tab="${i}" aria-pressed="${i===tab}">${ic(['HOME','SESSION','GEAR','BOOK'][i],24)}${[t('home'),t('session_tab'),t('settings'),subjectTitle()][i]}</button>`).join(''):''
  }else if(layout){
    nav.firstElementChild.style.transform='translateX('+100*tabs.indexOf(tab)+'%)'
    for(const button of nav.querySelectorAll('button'))button.setAttribute('aria-pressed',+button.dataset.tab===tab)
  }
  if(running)loading(true)
  if(reduced())return
  for(const [el,from] of [[$('.days i'),pos],[$('nav i'),previous]]) {
    if(el && from && from!==el.style.transform)el.animate([{transform:from},{transform:el.style.transform}],{duration:420,easing:'cubic-bezier(.2,.8,.24,1.08)'})
  }
  if(!dir)app.querySelectorAll('.segment i').forEach((el,i)=>{
    const from=oldSegment[i]
    if(from && from!==el.style.transform)el.animate([{transform:from},{transform:el.style.transform}],{duration:270,easing:'cubic-bezier(.3,.45,.2,1)'})
  })
  if(slideDay)animateCards(dir)
}
function go(next,dir=1){
  page=next;menu='';subject=''
  if(window.scrollY)window.scrollTo(0,0)
  render(dir)
}
function backPage(){
  if(subject){subject='';render(-1);return}
  const dest={details:'directory',directory:state.group&&isTeacher()?'main':'roles',roles:'main',welcome:'roles'}
  if(dest[page])go(dest[page],-1)
}
function selectDay(d){
  const index=Number(tab===1)
  const old=selected[index]
  selected[index]=d
  if(tab===3)subject=''
  if(old===d)return
  const dir=d>old?1:-1
  const target=$('#day')
  const chip=app.querySelector('[data-day="'+d+'"]')
  if(!target||!chip)return render(dir,true)
  const pill=$('.days i')
  const from=pill.style.transform
  app.querySelector('[data-day][aria-pressed=true]')?.setAttribute('aria-pressed','false')
  chip.setAttribute('aria-pressed','true')
  pill.classList.toggle('current',d===today())
  pill.style.transform='translateX('+100*([...chip.parentElement.children].indexOf(chip)-1)+'%)'
  target.innerHTML=dayCards(d)
  if(!reduced()){
    pill.animate([{transform:from},{transform:pill.style.transform}],{duration:420,easing:'cubic-bezier(.2,.8,.24,1.08)'})
    animateCards(dir)
  }
}
function move(dir,week=false){
  const {first,weeks,count}=options()
  const d=selected[Number(tab===1)]||first
  const mon=monday(d)
  const next=weeks[weeks.indexOf(mon)+dir]
  let idx=Math.round((date(d)-date(mon))/86400000)
  if(!week && idx+dir>=0 && idx+dir<count(mon))return selectDay(shift(d,dir))
  if(!next)return
  selectDay(shift(next,week?Math.min(idx,count(next)-1):dir>0?0:count(next)-1))
}
function preference(key,i){
  if(key==='history'){historyTab=i;return history()}
  state[key]=key==='theme'?['light','dark'][i]:key==='lang'?['ru','en'][i]:key==='style'?i+1:i
  if(!['style','theme'].includes(key))menu=''
  save()
  render()
}
document.addEventListener('click',async e=>{
  const b=e.target.closest('button')
  if(!b||b.disabled)return
  const {a,level,pick,id,tab:next,set,i,day,week,full,person:pid,menu:m,subject:s}=b.dataset
  if(a==='close')return modal.close()
  if(a==='back')return backPage()
  if(a==='levelback'){
    levels.pop()
    const {level,list}=levels.pop()
    return pickStep(level,list)
  }
  if(a==='roles')return go('roles')
  if(a==='student'){
    if(state.student)return sync(false,state.student)
    return go('welcome')
  }
  if(a==='teachers'){
    rosterTop=0
    query=''
    go('directory')
    return checkDirectory()
  }
  if(pid){
    rosterTop=$('.results').scrollTop
    person=catalog().teachers.find(g=>g.id===pid)
    return person ? go('details') : search()
  }
  if(id)return sync(false,id)
  if(a==='pick'||level!=null)return picker(Number(level||0))
  if(pick!=null)return choose(+pick)
  if(set)return preference(set,+i)
  if(m){menu=menu===m?'':m;return render()}
  if(full)return sheet(t('teacher_details'),`<h3>${text(full)}</h3>${full===b.textContent?'<p>'+t('teacher_full_unavailable')+'</p>':''}`)
  if(a==='audience')return sheet(text(b.parentElement.querySelector('h3').textContent),`<p style="white-space:pre-line">${text(b.textContent)}</p>`)
  if(next!=null){
    const order=[0,3,1,2]
    const dir=Math.sign(order.indexOf(+next)-order.indexOf(tab))
    tab=+next;go('main',dir);return
  }
  if(s!=null){subject=subjectList[+s];return render(1)}
  if(day)return selectDay(day)
  if(week)return move(+week,true)
  if(a==='today')return selectDay(options().first)
  if(a==='history'){historyTab=0;return history()}
  if(a==='refresh')return sync(true)
})
document.addEventListener('input',e=>{if(e.target.id==='search'){rosterTop=0;query=e.target.value;search()}})
modal.addEventListener('click',e=>{if(e.target===modal && e.clientY<modal.getBoundingClientRect().top)modal.close()})
let drag
app.addEventListener('touchstart',e=>{
  if(e.touches.length!==1){drag=null;return}
  if(!$('#day'))return
  const p=e.touches[0]
  drag={x:p.clientX,y:p.clientY,t:e.timeStamp,dx:0}
},{passive:true})
app.addEventListener('touchmove',e=>{
  if(!drag||!$('#day'))return
  const p=e.touches[0]
  const dx=p.clientX-drag.x,dy=p.clientY-drag.y
  if(!drag.dx && Math.abs(dy)>Math.abs(dx)){drag=null;return}
  if(Math.abs(dx)>7) {
    drag.dx=dx
    if(!reduced())$('#day').style.transform=`translateX(${dx*.55}px)`
  }
},{passive:true})
function finish(e){
  if(!drag)return
  const {dx,t}=drag
  drag=null
  const el=$('#day')
  if(!el)return
  el.style.transform=''
  if(e.type==='touchend' && (Math.abs(dx)>100 || Math.abs(dx)>36 && Math.abs(dx)*1000/(e.timeStamp-t)>650))move(dx<0?1:-1)
  if(el.isConnected && dx && !reduced() && !el.getAnimations().length)
    el.animate([{transform:`translateX(${dx*.55}px)`},{transform:'none'}],{duration:180,easing:'ease-out'})
}
app.addEventListener('touchend',finish)
app.addEventListener('touchcancel',finish)
document.addEventListener('visibilitychange',()=>{if(!document.hidden && state.group){tick();foregroundRefresh(true)}})
window.addEventListener('online',()=>{if(state.group || alertKey) {last=0;sync()}})
let localDay=today()
function tick(){
  if(document.hidden || running || modal.open || drag || !$('#day'))return
  const now=today()
  if(now!==localDay){
    selected=selected.map(d=>d===localDay?null:d)
    localDay=now
    render()
  } else if(selected[tab]===now){
    const target=$('#day')
    const html=dayCards(now)
    if(html!==lastMinuteHTML)target.innerHTML=html
    lastMinuteHTML=html
  }
}
let lastMinuteHTML=''
setInterval(tick,60000)
setInterval(foregroundRefresh,15000)
$('#canvas').innerHTML=resources.vine
if('serviceWorker' in navigator){
  const controlled=!!navigator.serviceWorker.controller
  if(controlled)navigator.serviceWorker.addEventListener('controllerchange',()=>location.reload(),{once:true})
  navigator.serviceWorker.register('./sw.js',{updateViaCache:'none'}).catch(()=>toast(tr('Офлайн-режим недоступен','Offline mode unavailable')))
}
if(!state.index)save()
render(1)
if(state.group)sync()

