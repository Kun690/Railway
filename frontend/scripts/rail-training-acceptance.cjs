// Run against the railway preview and the SQL 01/02/03 fixtures.
const assert = require('node:assert/strict')
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')
const { mkdir } = require('node:fs/promises')
const baseURL = process.env.RAIL_PREVIEW || 'http://127.0.0.1:5173'
const prefix = '/palm/bank/rail/projects/'
const east = prefix + '1/sections/12/training'
const west = prefix + '2/sections/21/training'

function samplePdf() {
  const stream = 'BT /F1 14 Tf 40 140 Td (Site safety briefing) Tj ET'
  const objects = ['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Count 1 /Kids [3 0 R] >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 200] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>','<< /Length '+stream.length+' >>\nstream\n'+stream+'\nendstream']
  let pdf = '%PDF-1.4\n'
  const offsets = [0]
  for (const [index,object] of objects.entries()) {
    offsets.push(pdf.length);pdf += (index+1)+' 0 obj\n'+object+'\nendobj\n'
  }
  const start = pdf.length
  pdf += 'xref\n0 6\n0000000000 65535 f \n' + offsets.slice(1).map(n=>String(n).padStart(10,'0')+' 00000 n \n').join('')
  return Buffer.from(pdf+'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n'+start+'\n%%EOF\n')
}

async function main() {
  const browser = await chromium.launch({ executablePath:process.env.PLAYWRIGHT_CHROME_EXECUTABLE })
  const errors = []
  try {
    async function user(id) {
      const ctx = await browser.newContext({ baseURL,viewport:{ width:1440,height:1100 } })
      const res = await ctx.request.post('/palm/bank/user/login',{ data:{ phone:'13900000'+id,password:'RailDemo2026!' } })
      assert.equal((await res.json()).code,0)
      const page = await ctx.newPage()
      page.on('pageerror',e => errors.push(e.message))
      return { ctx,page }
    }
    async function data(ctx,url) {
      const res = await (await ctx.request.get(url)).json()
      assert.equal(res.code,0,res.msg)
      return res.data
    }
    async function open(page,id) {
      await page.goto('/benefit')
      await page.getByLabel('工作范围').selectOption('1/12')
      await page.getByLabel('班次或次数包').selectOption(String(id))
    }

    const member = await user(502), admin = await user(504), outside = await user(503)
    await open(member.page,301)
    const existing = await data(member.ctx,east+'/claims/activity/301')
    if (!existing) await member.page.getByRole('button',{name:'申请实训名额'}).click()
    await member.page.getByText('报名已确认',{exact:true}).waitFor()
    await member.page.reload()
    await member.page.getByText('报名已确认',{exact:true}).waitFor()
    const claim = await data(member.ctx,east+'/claims/activity/301')
    assert.equal(claim.status,'SUCCESS')
    assert.notEqual((await (await outside.ctx.request.get(west+'/claims/'+claim.eventId)).json()).code,0)
    assert.equal((await data(member.ctx,east+'/entitlements/me')).remainingQuota,0)

    await open(admin.page,301)
    for (const visibility of ['PROJECT','PUBLIC']) {
      const name = '现场交底-' + visibility + '.pdf'
      if (!(await data(admin.ctx,east+'/resources')).some(r => r.filename === name)) {
        await admin.page.locator('input[type=file]').setInputFiles({ name,mimeType:'application/pdf',
          buffer: samplePdf() })
        await admin.page.getByLabel('发布范围').selectOption(visibility)
        const saved = admin.page.waitForResponse(r=>r.url().endsWith('/resources') && r.request().method()==='POST')
        await admin.page.getByRole('button',{name:'上传资料'}).click()
        assert.equal((await (await saved).json()).code,0)
      }
    }
    // Exercise the media viewer with a locally generated clip. No camera or microphone is needed.
    const sampleFiles = [
      {name:'预览样本.png',mimeType:'image/png',buffer:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aBolAAAAASUVORK5CYII=','base64')},
      {name:'资料归档.zip',mimeType:'application/zip',buffer:Buffer.from([80,75,5,6,...Array(18).fill(0)])}
    ]
    await admin.page.bringToFront()
    const clip = await admin.page.evaluate(async()=>{
      const canvas = document.createElement('canvas')
      canvas.width=64;canvas.height=48
      document.body.appendChild(canvas)
      const context=canvas.getContext('2d'), stream=canvas.captureStream(0)
      const track=stream.getVideoTracks()[0]
      const mimeType = ['video/mp4;codecs=vp9','video/mp4;codecs=avc1','video/mp4'].find(type=>MediaRecorder.isTypeSupported(type))
      if (!mimeType) throw new Error('当前 Chrome 不支持 MP4 编码')
      const recorder=new MediaRecorder(stream,{mimeType})
      const chunks=[]
      recorder.ondataavailable = e=>{ if (e.data.size) chunks.push(e.data) }
      const stopped=new Promise(resolve=>{recorder.onstop=resolve})
      recorder.start(200)
      for (let frame=0;frame<15;frame++) {
        context.fillStyle=frame%2?'#566':'#8ab';context.fillRect(0,0,64,48);track.requestFrame()
        await new Promise(r=>setTimeout(r,100))
      }
      recorder.stop();await stopped;track.stop();canvas.remove()
      const bytes=new Uint8Array(await new Blob(chunks).arrayBuffer())
      if (!bytes.length) throw new Error('Chrome MP4 编码器未输出数据 '+mimeType)
      return [...bytes]
    })
    sampleFiles.push({name:'培训预览.mp4',mimeType:'video/mp4',buffer:Buffer.from(clip)})
    for (const sample of sampleFiles) {
      if (!(await data(admin.ctx,east+'/resources')).some(r=>r.filename===sample.name)) {
        const saved=await admin.ctx.request.post(east+'/resources',{multipart:{visibility:'PROJECT',file:sample}})
        const response=await saved.json()
        assert.equal(response.code,0,sample.name+' '+response.msg)
      }
    }
    const files = await data(admin.ctx,east+'/resources')
    const mediaUrl = name=>east+'/resources/'+files.find(r=>r.filename===name).id
    assert.deepEqual(await member.page.evaluate(async url=>{
      const img=new Image()
      img.src=url;await img.decode();return [img.naturalWidth,img.naturalHeight]
    },mediaUrl('预览样本.png')),[1,1])
    assert.deepEqual(await member.page.evaluate(url=>new Promise((resolve,reject)=>{
      const video=document.createElement('video')
      video.onloadeddata=()=>{resolve([video.videoWidth,video.videoHeight]);video.removeAttribute('src');video.load()}
      video.onerror=()=>reject(new Error('无法解码演示视频'))
      video.preload='auto';video.src=url
    }),mediaUrl('培训预览.mp4')),[64,48])
    const zip=await member.ctx.request.get(mediaUrl('资料归档.zip'))
    assert.match(zip.headers()['content-disposition'],/^attachment/)
    assert.deepEqual(await zip.body(),sampleFiles[1].buffer)
    const projectFile = files.find(f => f.filename === '现场交底-PROJECT.pdf')
    const publicFile = files.find(f => f.filename === '现场交底-PUBLIC.pdf')
    const publicRead = await outside.ctx.request.get(west+'/resources/'+publicFile.id)
    assert.equal(publicRead.headers()['content-type'],'application/pdf')
    assert.deepEqual(await publicRead.body(),samplePdf())
    const download = await member.ctx.request.get(east+'/resources/'+projectFile.id+'?download=true')
    assert.match(download.headers()['content-disposition'],/^attachment/)
    assert.notEqual((await (await outside.ctx.request.get(west+'/resources/'+projectFile.id)).json()).code,0)
    assert.ok(!(await data(outside.ctx,west+'/resources')).some(f=>f.id===projectFile.id))
    const unauthorized = await member.ctx.request.post(east+'/activities/301/attendance',{data:{}})
    assert.notEqual((await unauthorized.json()).code,0)
    await admin.page.getByLabel('实际参加人员').selectOption('1003')
    await admin.page.getByLabel('培训日期').fill(new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Shanghai'}).format(new Date()))
    await admin.page.getByLabel('培训内容').fill('临边作业防护检查')
    await admin.page.getByLabel('成绩或考核结果').fill('合格')
    await admin.page.getByLabel('培训资料',{exact:true}).selectOption(String(projectFile.id))
    await admin.page.getByRole('button',{name:'保存出勤'}).click()
    await admin.page.getByText('出勤已写入人员档案').waitFor()
    await member.page.goto('/rail')
    await member.page.getByRole('cell',{name:'宋宁'}).getByRole('button').click()
    await member.page.getByText(/临边作业防护检查/).waitFor()
    assert.equal((await data(member.ctx,east+'/people/1003')).filter(r=>r.activityId===301).length,1)
    const priorArchive = await data(admin.ctx,east+'/people/1004')
    const invalid = await admin.ctx.request.post(east+'/activities/303/attendance',{data:{
      people:[1004,2001],day:'2026-12-05',content:'日常培训',grade:'合格' }})
    assert.notEqual((await invalid.json()).code,0)
    assert.deepEqual(await data(admin.ctx,east+'/people/1004'),priorArchive)
    const daily = await admin.ctx.request.post(east+'/activities/303/attendance',{data:{
      people:[1003,1004],day:'2026-12-05',content:'日常安全交底',grade:'已完成' }})
    assert.equal((await daily.json()).code,0)
    await admin.page.getByLabel('班次或次数包').selectOption('302')
    if (!(await data(admin.ctx,east+'/claims/activity/302'))) await admin.page.getByRole('button',{name:'领取权益'}).click()
    await admin.page.getByText('领取成功',{exact:true}).waitFor()
    assert.equal((await data(admin.ctx,east+'/entitlements/me')).entitlements.find(e=>e.sourceActivityId===302).totalQuota,2)
    assert.equal((await data(admin.ctx,west+'/entitlements/me')).remainingQuota,0)
    await admin.page.reload()
    await admin.page.getByText('领取成功',{exact:true}).waitFor()
    assert.equal(await admin.page.getByLabel('工作范围').inputValue(),'1/12')
    assert.equal(await admin.page.getByLabel('班次或次数包').inputValue(),'302')
    await mkdir('target/acceptance',{recursive:true})
    await admin.page.screenshot({ path:'target/acceptance/rail-training.png',fullPage:true })
    console.log('PASS practical confirmation/reload, PDF retrieval, PNG and MP4 decode, ZIP download, attendance archive, daily group registration, project quota')

    let polls=0, posts=0, confirmed=false, failRecover=false
    const mockStatus = () => ({eventId:'poll-test',activityId:301,status:confirmed?'SUCCESS':'PROCESSING',quotaAmount:1})
    await member.page.route('**/training/claims/activity/301',route=>route.fulfill({json:failRecover
      ? {code:1,msg:'状态暂不可用',data:null} : {code:0,data:mockStatus()} }))
    await member.page.route('**/training/claims/poll-test',route=>{ polls++;return route.fulfill({json:{code:0,data:mockStatus()}}) })
    await member.page.route('**/training/activities/301/claim',route=>{ posts++;return route.abort() })
    await open(member.page,301)
    await member.page.waitForFunction(() => document.body.textContent.includes('报名处理中'))
    const deadline = Date.now()+16000
    while (polls<8 && Date.now()<deadline) await new Promise(r=>setTimeout(r,200))
    await new Promise(r=>setTimeout(r,1300))
    assert.equal(polls,8)
    confirmed=true
    await member.page.getByRole('button',{name:'刷新状态'}).click()
    await member.page.getByText('报名已确认',{exact:true}).waitFor()
    failRecover=true
    await member.page.reload()
    await member.page.getByRole('button',{name:'重试查询状态'}).waitFor()
    assert.ok(await member.page.getByRole('button',{name:'待确认领取状态'}).isDisabled())
    assert.equal(posts,0)
    assert.deepEqual(errors,[])
    console.log('PASS scoped recovery failure disables submit, 8 polls then manual refresh, zero POSTs')
  } finally { await browser.close() }
}
// Invoked while the integration fixture's Redis process is stopped. Use the
// member's existing session and verify both the detail response and the DOM.
async function verifyUnavailableTraining({appPort,uiPort,project,section,activity,title,cookie,remaining,total,screenshot}) {
  const {preview}=await import('vite')
  const server=await preview({root:require('node:path').resolve(__dirname,'..'),mode:'railway',
    build:{outDir:'target/rail-dist'},preview:{host:'127.0.0.1',port:uiPort,strictPort:true,
      proxy:{'/palm':{target:'http://127.0.0.1:'+appPort,changeOrigin:true}}}})
  let browser
  try {
    browser=await chromium.launch({executablePath:process.env.PLAYWRIGHT_CHROME_EXECUTABLE})
    const url='http://127.0.0.1:'+uiPort
    const context=await browser.newContext({baseURL:url,viewport:{width:1440,height:1100}})
    const split=cookie.indexOf('=')
    assert.ok(split>0)
    await context.addCookies([{url,name:cookie.slice(0,split),value:cookie.slice(split+1)}])
    const page=await context.newPage(), errors=[]
    page.on('pageerror',e=>errors.push(e.message))
    const detail=page.waitForResponse(r=>new URL(r.url()).pathname===prefix+project+'/sections/'+section+'/training/activities/'+activity)
    await page.goto('/benefit?scope='+project+'/'+section)
    await page.getByLabel('班次或次数包').selectOption(String(activity))
    const result=await (await detail).json()
    assert.equal(result.code,0)
    assert.equal(result.data.id,activity)
    assert.equal(result.data.displayStock,remaining)
    await page.getByRole('heading',{name:title,exact:true}).waitFor()
    const stock=page.locator('dt').filter({hasText:'剩余名额'}).locator('..').locator('dd')
    assert.equal((await stock.innerText()).trim(),remaining+' / '+total)
    assert.equal(await page.getByLabel('工作范围').inputValue(),project+'/'+section)
    assert.deepEqual(errors,[])
    await page.screenshot({path:screenshot,fullPage:true})
    console.log('PASS Chrome Redis offline, selected practical shows MySQL seats',remaining,'/',total)
  } finally {
    await browser?.close()
    await new Promise(resolve=>server.httpServer.close(resolve))
  }
}
module.exports={samplePdf,verifyUnavailableTraining}
if(require.main===module) main().catch(error=>{console.error(error);process.exitCode=1})
