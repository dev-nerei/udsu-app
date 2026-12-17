const {webkit, chromium, devices} = require('playwright')
const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs')
const mime = {woff2:'font/woff2',js:'text/javascript', css:'text/css',html:'text/html',json:'application/json',png:'image/png',webmanifest:'application/manifest+json'}
let failNext=false, releaseIndex, requests=0
const gate=new Promise(resolve=>{releaseIndex=resolve})
const server = http.createServer(async(req,res)=>{
  const path = new URL(req.url,'http://localhost').pathname.replace(/^\/udsu-app\//,'') || 'index.html'
  if(path==='data/index.json'){requests++;await gate}
  if (failNext && path==='data/index.json') {failNext=false;return res.writeHead(503).end()}
  if (!/^[\w.\/-]+$/.test(path) || path.includes('..') || !fs.existsSync('public/'+path)) return res.writeHead(404).end()
  res.setHeader('content-type',mime[path.split('.').pop()] || 'application/octet-stream')
  fs.createReadStream('public/'+path).pipe(res)
})
async function run(){
  const chrome=process.argv.includes('--chrome')
  const browser = chrome ? await chromium.launch({channel:'chrome'}) : await webkit.launch()
  try {
    const ctx = await browser.newContext({...devices[chrome?'Pixel 5':'iPhone 13'], locale:'ru-RU'})
    const page = await ctx.newPage()
    page.setDefaultTimeout(12000)
    const errors=[]
    page.on('pageerror',e=>errors.push(String(e)))
    await page.addInitScript(()=>{
      const network=window.fetch.bind(window)
      window.manualChecks=0
      window.fetch=async (url,options)=>{
        if(String(url).startsWith('https://udsu-refresh.dev-nerei.workers.dev/')){
          if(String(url).endsWith('/manual'))window.manualChecks++
          return new Response(JSON.stringify({status:'queued',at:Date.now()}),{status:200})
        }
        return network(url,options)
      }
    })
    await page.goto('http://127.0.0.1:8137/udsu-app/')
    const live=await page.locator('meta[name=college-refresh]').count()
    const click=selector=>page.locator(selector).first().click()
    const pick=label=>page.locator('dialog .pick-row').filter({hasText:label}).first().click()
    const shot=async label=>{
      await page.evaluate(()=>document.fonts.ready)
      await page.waitForTimeout(720)
      await page.screenshot({path:'screens/'+(chrome?'android-':'')+label+'.png',animations:'disabled'})
      assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
    }
    await shot('roles')
    assert.equal(await page.locator('[data-a=refresh]').count(),0)
    await click('[data-set=lang][data-i="1"]')
    await page.getByText('Who are you?').waitFor()
    await click('[data-set=lang][data-i="0"]')
    await click('[data-a=teachers]')
    await page.waitForSelector('.thumb:visible')
    await page.waitForTimeout(300)
    const thumb=page.locator('.thumb')
    const list=page.locator('.results')
    assert.equal(await thumb.evaluate(el=>getComputedStyle(el).opacity),'0')
    const box=await list.boundingBox()
    await list.evaluate(el=>el.scrollTop=1)
    await page.waitForSelector('.thumb.active')
    const grip=await thumb.boundingBox()
    assert(grip.y>=box.y+15)
    const x=grip.x+22, y=grip.y+grip.height/2
    await page.mouse.move(x,y)
    await page.mouse.down()
    await page.mouse.move(x,y+240,{steps:10})
    await page.waitForFunction(()=>document.querySelector('.results').scrollTop>500 && document.querySelector('.thumb.held b')?.textContent)
    await shot('roster')
    await page.mouse.up()
    assert.equal(await page.evaluate(()=>getSelection().toString()),'')
    await list.evaluate(el=>el.scrollTop=el.scrollHeight)
    await page.waitForTimeout(200)
    const bottom=await thumb.boundingBox()
    assert(Math.abs(box.y+box.height-bottom.y-bottom.height-16)<2)
    await page.waitForFunction(()=>getComputedStyle(document.querySelector('.thumb')).opacity==='0')
    assert.equal(await thumb.evaluate(el=>getComputedStyle(el).pointerEvents),'none')
    const scrollPosition=await list.evaluate(el=>el.scrollTop)
    await page.locator('.results').evaluate(el=>{
      const r=el.getBoundingClientRect()
      document.elementFromPoint(r.left+70,r.top+80).closest('button').click()
    })
    await page.waitForSelector('.page-details')
    await click('.back')
    await page.waitForSelector('.results')
    assert(Math.abs(await page.locator('.results').evaluate(el=>el.scrollTop)-scrollPosition)<2)
    await page.fill('#search','Иванов Александр')
    await page.waitForSelector('.thumb[hidden]',{state:'attached'})
    await page.waitForSelector('[data-person]')
    await click('.back')
    await click('[data-a=student]')
    await shot('welcome')
    assert(await page.evaluate(()=>document.querySelector('.primary').getBoundingClientRect().bottom<=innerHeight+1))
    await click('[data-a=pick]')
    await page.waitForSelector('.pick-row')
    await shot('department')
    assert.equal(requests,1)
    releaseIndex()
    await pick('Инженерное')
    await pick('Сетевое')
    await pick('Подгруппа 13')
    await page.waitForSelector('.days')
    await page.evaluate(()=>navigator.serviceWorker.ready.then(()=>true))
    assert.match(await page.locator('header').innerText(),/09.02.06/)
    for (const width of [320,390]) {
      await page.setViewportSize({width,height:800})
      const backdrop=await page.locator('#canvas').boundingBox()
      for (const tab of [0,1,2]) {
        await click('[data-tab="'+tab+'"]')
        assert.deepEqual(await page.locator('#canvas').boundingBox(),backdrop)
        assert(await page.evaluate(()=>['#canvas','.vine','#app'].every(s=>!document.querySelector(s).getAnimations().length)))
        await shot(width+'-'+tab)
        if(tab===2){
          assert(await page.locator('.update>span').evaluate(el=>{
            el.scrollIntoView({block:'center'})
            const range=document.createRange()
            range.selectNodeContents(el.firstChild)
            return range.getClientRects().length===1
          }))
          const before=await page.locator('.update small').innerText()
          const original=await page.locator('.source-check').innerText()
          const count=requests
          await page.waitForTimeout(1050)
          await click('.update')
          await page.waitForSelector('.update:not(.busy)')
          if(!live)assert.notEqual(await page.locator('.update small').innerText(),before)
          assert.equal(requests,count+1)
          assert.equal(await page.locator('.source-check').innerText(),original)
          await page.waitForSelector('#toast:not(:empty)')
          if(live){
            assert.equal(await page.evaluate(()=>window.manualChecks),1)
            assert.match(await page.locator('#toast').innerText(),/колледжа|уже идёт/)
          }else assert.match(await page.locator('#toast').innerText(),/GitHub/)
          await shot(width+'-refresh')
        }
      }
    }
    await click('[data-set=theme][data-i="1"]')
    const author=page.locator('a[href="https://github.com/dev-nerei"]')
    for(const lang of [1,0]){
      await click('[data-menu=lang]')
      await click('[data-set=lang][data-i="'+lang+'"]')
      await click('[data-set=theme][data-i="'+(1-lang)+'"]')
      assert.equal(await author.locator('small').innerText(),'dev-nerei')
      assert.match(await author.innerText(),lang?/Author/:/Автор/)
      assert.equal(await author.locator('i svg').evaluate(svg=>getComputedStyle(svg).fill),'rgb(255, 255, 255)')
      if(lang===0)assert.equal(await author.locator('span').evaluate(el=>getComputedStyle(el).color),'rgb(255, 255, 255)')
      await author.evaluate(el=>el.scrollIntoView({block:'center'}))
      await shot('author-'+lang)
    }
    for(const key of ['shared','doubt']){
      await click('[data-menu="'+key+'"]')
      assert.equal(await page.locator('[data-set="'+key+'"]').count(),10)
      assert.match(await page.locator('[data-set="'+key+'"][data-i="9"]').innerText(),/Не выделять цветом/)
      if(key==='shared'){
        await page.locator('[data-set="shared"][data-i="9"]').evaluate(el=>el.scrollIntoView({block:'center'}))
        await shot('colors')
      }
      await click('[data-set="'+key+'"][data-i="9"]')
    }
    await click('[data-menu=style]')
    for(const i of [0,1,2]){
      await click('[data-set=style][data-i="'+i+'"]')
      await page.waitForSelector('.s'+(i+1))
      if(i===1)for(const theme of [0,1]){
        await click('[data-set=theme][data-i="'+theme+'"]')
        await page.locator('.s2').evaluate(el=>el.scrollIntoView({block:'center'}))
        await shot('style2-'+theme)
        const icons=await page.locator('.s2 .type svg,.s2 .band svg').evaluateAll(nodes=>nodes.map(el=>{
          const s=getComputedStyle(el)
          return s.fill==='none' && s.stroke===s.color && s.stroke!=='rgb(0, 0, 0)'
        }))
        assert.deepEqual(icons,[true,true])
      }
    }
    await page.evaluate(()=>{
      const sample=document.createElement('div')
      sample.innerHTML=card({time:'15:30',end:'17:00',number:5,subject:'Иностранный язык в профессиональной деятельности',teacher:'Гай М.Д.',room:'111',building:'4'},today(),true)
      sample.innerHTML+=card({time:'17:10',end:'18:40',number:6,subject:'Психология общения',teacher:'Чухланцева К.Л.',room:'111',building:'4'},today(),true)
      sample.style.cssText='position:fixed;left:16px;top:125px;z-index:10;background:var(--bg)'
      document.body.append(sample)
      sample.style.width='calc(100% - 32px)'
      sample.id='sample'
    })
    const longTitle=[]
    for(const width of [320,360,375,412,430,390]){
      await page.setViewportSize({width,height:800})
      longTitle.push(await page.locator('#sample').evaluate(sample=>{
        const title=sample.querySelector('h3')
        return [...sample.querySelectorAll('article')].every(article=>{
          const heading=article.querySelector('h3')
          const css=getComputedStyle(heading)
          const line=parseFloat(css.lineHeight)
          const place=article.querySelector('.place').getBoundingClientRect()
          const times=article.querySelector('.times').getBoundingClientRect()
          if(Math.abs(place.top-times.top)>1 || place.left<heading.getBoundingClientRect().right-1)return false
          if((css.hyphens||css.webkitHyphens)!=='none' || heading.scrollWidth>heading.clientWidth+1)return false
          if(heading!==title && innerWidth===375 && Math.abs(heading.getBoundingClientRect().height-2*line)>2)return false
          return [...heading.textContent.matchAll(/\S+/g)].every(match=>{
            const range=document.createRange()
            range.setStart(heading.firstChild,match.index)
            range.setEnd(heading.firstChild,match.index+match[0].length)
            return range.getBoundingClientRect().height<line*1.5
          })
        })
      }))
    }
    await page.locator('#sample').screenshot({path:'screens/'+(chrome?'android-':'')+'long.png'})
    await page.locator('#sample').evaluate(el=>{
      const original=el.querySelector('article')
      el.replaceChildren()
      el.style.cssText='position:fixed;inset:0;z-index:10;background:linear-gradient(155deg,#093e39,#031310 60%,#0c2537);padding:4px 16px'
      const names=['Полное название','С подзаголовком','Короткое с раскрытием']
      for(const [i,name] of names.entries()){
        const label=document.createElement('div')
        label.style.cssText='margin:16px 4px 8px;font-size:14px;font-weight:600;color:var(--accent)'
        label.textContent=(i+1)+'  ·  '+name
        const item=original.cloneNode(true)
        const heading=item.querySelector('h3')
        if(i===0)heading.style.cssText='font-size:clamp(14px,9cqi,17px);text-wrap:balance'
        if(i===1)heading.innerHTML='Иностранный язык<span style="display:block;margin-top:3px;font-size:14px;letter-spacing:0;font-weight:500;line-height:1.28">в профессиональной деятельности</span>'
        if(i===2)heading.innerHTML='Иностранный язык <span style="color:var(--accent)">'+ic('CHEVRON_RIGHT',15)+'</span>'
        el.append(label,item)
      }
      el.style.height=el.lastElementChild.getBoundingClientRect().bottom+18+'px'
      el.style.bottom='auto'
    })
    await page.locator('#sample').screenshot({path:'screens/'+(chrome?'android-':'')+'titles.png'})
    await page.locator('#sample').evaluate(el=>el.remove())
    assert(longTitle.every(Boolean),JSON.stringify(longTitle))
    await click('[data-a=roles]')
    await click('[data-a=teachers]')
    await page.fill('#search','Иванов Александр')
    await click('[data-person]')
    await click('.choose')
    await page.waitForSelector('[data-tab="3"]')
    await shot('faculty')
    await click('[data-tab="3"]')
    await shot('subjects')
    await click('[data-tab="2"]')
    await click('[data-a=roles]')
    await click('[data-a=student]')
    await page.waitForSelector('header')
    await shot('dark')
    const dayBefore=await page.locator('[data-day][aria-pressed=true]').getAttribute('data-day')
    await page.evaluate(()=>{
      const drag=(type,x)=>{
        const event=new Event(type,{bubbles:true,cancelable:true})
        event.touches=[{clientX:x,clientY:360}]
        document.querySelector('#day').dispatchEvent(event)
      }
      drag('touchstart',275);drag('touchmove',120);drag('touchend',90)
    })
    assert.notEqual(await page.locator('[data-day][aria-pressed=true]').getAttribute('data-day'),dayBefore)
    await click('[data-a=today]')
    failNext=true
    await click('[data-a=refresh]')
    await page.waitForSelector('#toast:not(:empty)')
    assert.equal(failNext,false)
    assert.equal(await page.locator('.notice').count(),0)
    await page.waitForFunction(()=>!!navigator.serviceWorker.controller)
    await page.evaluate(()=>caches.match(location.href,{ignoreSearch:true}).then(response=>{
      if (!response) throw Error('Missing offline shell')
    }))
    const url = page.url()
    await page.goto('about:blank')
    server.close()
    server.closeAllConnections()
    await page.goto(url)
    await page.waitForSelector('.days')
    await page.waitForSelector('.notice')
    await page.waitForSelector('html.dark')
    await click('[data-tab="2"]')
    for(const key of ['shared','doubt'])assert.match(await page.locator('[data-menu="'+key+'"]').innerText(),/Без цвета/)
    console.log(chrome?'Chromium':'WebKit','passed offline navigation, 503 retry, swipe, profile and layout tests')
    assert.deepEqual(errors,[])
  } finally {await browser.close()}
}
if(!process.argv.includes('--chrome')){
  require('node:child_process').execFileSync(process.execPath,[__filename,'--chrome'],{stdio:'inherit'})
}
server.listen(8137,'127.0.0.1',()=>run().catch(e=>{console.error(e);process.exitCode=1}).finally(()=>server.close()))
