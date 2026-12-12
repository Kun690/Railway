const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const http = require('node:http')
const { randomUUID } = require('node:crypto')
const net = require('node:net')
const { once } = require('node:events')
const { randomInt } = require('node:crypto')
const { execFileSync, spawn } = require('node:child_process')
const { setTimeout: wait } = require('node:timers/promises')
const port = Number(process.env.RAIL_DB_PORT)
assert.ok(Number.isInteger(port) && port > 0 && process.env.RAIL_DB_PASSWORD)
const project = randomInt(1000000,90000000)
const alternateProject=project+100000000
const tag='rail-cases-it-'+project
const dir=fs.mkdtempSync(path.resolve('target/rail-cases-'))
const log=fs.openSync(path.join(dir,'process.log'),'a')
const childOptions={windowsHide:true,stdio:['ignore',log,log]}
const broker='127.0.0.1:19092'
let app,redis,redisPort,appPort,uiPort,base,upstream,modelPort,seeded=false
let lastPrompt=''
const timers=new Set()
const sql = input => execFileSync('mysql',['-h','127.0.0.1','-P',String(port),'-u',process.env.RAIL_DB_USERNAME || 'railway_app',
  '--default-character-set=utf8mb4','--batch','--skip-column-names','railway_demo'],{input,encoding:'utf8',windowsHide:true,
  env:{...process.env,MYSQL_PWD:process.env.RAIL_DB_PASSWORD}}).trim()
async function freePort() {
  const server = net.createServer()
  server.listen(0,'127.0.0.1'); await once(server,'listening')
  const p = server.address().port
  await new Promise(resolve => server.close(resolve))
  return p
}
async function until(fn,description) {
  const end=Date.now()+65000
  while (Date.now()<end) { if (await fn()) return; await wait(300) }
  throw new Error('Timeout: '+description+'; log '+dir)
}
async function stop(child) {
  if (!child || child.exitCode !== null || child.signalCode !== null) return
  const closed=once(child,'exit'); child.kill(); await closed
}
function redisCli(...args) { return execFileSync('redis-cli',['-h','127.0.0.1','-p',String(redisPort),...args],{encoding:'utf8',windowsHide:true,stdio:['ignore','pipe',log]}).trim() }
async function startRedis() {
  redis=spawn('redis-server',['--bind','127.0.0.1','--port',String(redisPort),'--dir',dir,'--dbfilename','test.rdb'],childOptions)
  await until(()=>{ try { return redisCli('PING')==='PONG' } catch { return false } },'private Redis')
}
async function startApp(enabled, options={}) {
  const listen=options.port || appPort
  const jar='palm-bank-life-web/target/palm-bank-life-web.jar'
  const clockPath='com/life/bank/palm/acceptance/NextBusinessDayApplication.class'
  if (options.tomorrow) {
    const dest=path.join(dir,'clock',clockPath)
    fs.mkdirSync(path.dirname(dest),{recursive:true})
    fs.copyFileSync(path.join('palm-bank-life-web/target/test-classes',clockPath),dest)
  }
  const launcher=options.tomorrow ? ['-Dloader.main=com.life.bank.palm.acceptance.NextBusinessDayApplication',
    '-Dloader.path='+path.join(dir,'clock'),'-cp',jar,'org.springframework.boot.loader.PropertiesLauncher'] : ['-jar',jar]
  const modelArgs=options.live ? ['--deepseek.api-url=https://api.deepseek.com/chat/completions'] :
    ['--deepseek.api-key=loopback-test','--deepseek.api-url=http://127.0.0.1:'+modelPort+'/model']
  const config=JSON.stringify({singleServerConfig:{address:'redis://127.0.0.1:'+redisPort,database:14,
    timeout:1000,retryAttempts:1,retryInterval:150,connectionMinimumIdleSize:2,connectionPoolSize:8},threads:2,nettyThreads:4})
  const child=spawn('java',['-Xmx360m','-Dfile.encoding=UTF-8',...launcher,
    '--spring.profiles.active=railway','--server.port='+listen,'--spring.redis.redisson.config='+config,
    '--spring.kafka.bootstrap-servers='+broker,'--benefit.kafka.bootstrap-servers='+broker,
    '--spring.kafka.listener.auto-startup='+enabled,'--benefit.kafka.topic='+tag,
    '--benefit.kafka.dlt-topic='+tag+'.DLT','--benefit.kafka.group-id='+tag+'-issuer',
    '--benefit.kafka.retry-backoff-millis=150','--benefit.cache.warmup-enabled='+Boolean(options.warmup),
    '--benefit.cache.warmup-initial-delay-millis=2000','--benefit.cache.warmup-fixed-delay-millis=2000',
    '--app.cors.allowed-origins=http://127.0.0.1:'+uiPort,'--community.social.max-following=2',...modelArgs, '--trade.board.refresh-enabled=false'],childOptions)
  if (!options.port) app=child
  try {
    await until(async()=>{ if (child.exitCode !== null) throw new Error('Application exited; '+dir)
      try { return (await fetch('http://127.0.0.1:'+listen+'/palm/bank/rail/scopes')).ok } catch { return false } },'test API')
    return child
  } catch (e) { await stop(child); throw e }
}
async function login(id) {
  const res=await fetch(base+'/user/login',{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({phone:'13900000'+id,password:'RailDemo2026!'})})
  const result=await res.json()
  assert.equal(result.code,0,result.msg)
  return res.headers.get('set-cookie').split(';')[0]
}

// Every durable fixture in this test is owned by a fresh project.
const id = project*10
const selection = section => '/rail/projects/'+project+'/sections/'+section
const a=selection(11), b=selection(12), other='/rail/projects/2/sections/21'
const endpoint = (section,path) => section+'/community/'+path
async function api(cookie,path,method='GET',body) {
  const response=await fetch(base+path,{method,headers:{Cookie:cookie,'Content-Type':'application/json'},
    body:body===undefined ? undefined : JSON.stringify(body)})
  assert.equal(response.status,200,path)
  const result=await response.json()
  return result
}
function ok(result) { assert.equal(result.code,0,result.msg); return result.data }
function denied(result) { assert.notEqual(result.code,0); assert.equal(result.data,null) }
function seed(core=false) {
  sql(`START TRANSACTION;
    INSERT INTO rail_project(id,name) VALUES(${project},'${tag}'),(${alternateProject},'${tag}-alternate');
    INSERT INTO rail_section VALUES(${alternateProject},12,'B2');
    INSERT INTO rail_project_member VALUES(${alternateProject},501,1,0),(${alternateProject},502,1,0);
    INSERT INTO rail_section_role VALUES(${alternateProject},12,501,'MEMBER',1),(${alternateProject},12,502,'MEMBER',1);
    INSERT INTO rail_section VALUES(${project},11,'A'),(${project},12,'B');
    INSERT INTO rail_project_member VALUES(${project},501,1,1),(${project},502,1,0),${core ? '' : `(${project},503,1,0),`}(${project},504,1,0);
    INSERT INTO rail_section_role VALUES
      (${project},11,501,'MATERIAL_CLERK',1),(${project},12,501,'MATERIAL_CLERK',1),
      (${project},12,502,'MEMBER',1),${core ? `(${project},12,504,'TRAINING_ADMIN',1),` : `(${project},12,503,'MEMBER',1),`}
      (${project},11,504,'SAFETY_DIRECTOR',1),(${project},12,504,'SAFETY_DIRECTOR',1);
    INSERT INTO rail_person(id,project_id,section_id,person_no,person_type,name,user_id)
      VALUES(${id},${project},12,'S1','LABOUR','Test Person',502);
    INSERT INTO rail_depot VALUES(${id},${project},11,'A'),(${id+1},${project},12,'B');
    INSERT INTO rail_depot_grant VALUES(${project},${id},504,0),(${project},${id+1},504,0)${core ? `,(${project},${id},501,1),(${project},${id+1},501,1)` : ''};
    INSERT INTO rail_stock VALUES(${id},${project},${id},1,${core ? 100 : 87.50}),(${id+1},${project},${id+1},1,${core ? 20 : 32.50});
    INSERT INTO rail_movement(request_no,project_id,actor_id,actor_name,spec_id,spec_name,unit,from_id,to_id,kind,quantity,source,document_line,business_time) VALUES
      ('a${id}',${project},501,'SENSITIVE_NAME',1,'防护网','平方米',NULL,${id},'OPENING',100,'OPENING','oa',CURDATE()-INTERVAL 2 DAY),
      ('b${id}',${project},501,'SENSITIVE_NAME',1,'防护网','平方米',NULL,${id+1},'OPENING',20,'OPENING','ob',CURDATE()-INTERVAL 2 DAY)${core ? '' : `,
      ('t${id}',${project},501,'SENSITIVE_NAME',1,'防护网','平方米',${id},${id+1},'TRANSFER',12.50,'HANDOVER','SENSITIVE_LINE',CURDATE()-INTERVAL 1 DAY)`};
    INSERT INTO ai_benefit_activity(id,activity_name,status,total_stock,available_stock,quota_amount,begin_time,end_time)
      VALUES(${id},'test practical',${core ? 2 : 1},${core ? 1 : 2},1,1,CURDATE()-INTERVAL 3 DAY,${core ? 'CURDATE()+INTERVAL 1 DAY' : 'CURDATE()-INTERVAL 1 DAY'}),
      (${id+1},'test office',1,10,0,2,CURDATE()-INTERVAL 2 DAY,CURDATE()+INTERVAL 1 DAY);
    INSERT INTO rail_activity(activity_id,project_id,section_id,kind,created_by) VALUES
      (${id},${project},12,'PRACTICAL',504),(${id+1},${project},12,'OFFICE',504);
    INSERT INTO user_ai_entitlement(id,activity_id,user_id,total_quota) VALUES(${id},${id+1},504,2);
    ${core ? '' : `INSERT INTO ai_benefit_claim(id,event_id,activity_id,user_id,person_id,quota_amount,claim_status,request_id,occurred_at)
      VALUES(${id},'evt${id}',${id},502,${id},1,1,'req${id}',CURDATE()-INTERVAL 1 DAY);
    INSERT INTO rail_training_attendance VALUES(${id},${id},CURDATE()-INTERVAL 1 DAY,'SENSITIVE_NOTE','通过',NULL,504,NOW());
    INSERT INTO rail_resource(project_id,section_id,visibility,filename,media_type,byte_count,payload,uploaded_by)
      VALUES(${project},12,'PROJECT','sample.pdf','application/pdf',9,'%PDF-case',504);`}
    COMMIT;`)
  seeded=true
}
function cleanup() {
  assert.equal(sql('SELECT name FROM rail_project WHERE id='+project),tag)
  assert.equal(sql('SELECT name FROM rail_project WHERE id='+alternateProject),tag+'-alternate')
  sql(`START TRANSACTION;
    CREATE TEMPORARY TABLE case_ids AS SELECT id FROM community_post WHERE project_id IN (${project},${alternateProject});
    DELETE FROM reply WHERE comment_id IN (SELECT id FROM comment WHERE comment_entity_id IN(SELECT id FROM case_ids));
    DELETE FROM comment WHERE comment_entity_id IN (SELECT id FROM case_ids);
    DELETE FROM collect_data WHERE collect_entity_id IN (SELECT id FROM case_ids);
    DELETE FROM zan_data WHERE zan_entity_id IN (SELECT id FROM case_ids);
    DELETE FROM community_post_view WHERE post_id IN (SELECT id FROM case_ids);
    DELETE FROM community_post_heat_event WHERE post_id IN (SELECT id FROM case_ids);
    DELETE FROM community_post WHERE project_id IN (${project},${alternateProject});
    DELETE FROM community_author_revision WHERE project_id IN (${project},${alternateProject});
    DELETE FROM community_follow WHERE project_id IN (${project},${alternateProject});
    DELETE FROM rail_section_role WHERE project_id=${alternateProject}; DELETE FROM rail_project_member WHERE project_id=${alternateProject};
    DELETE FROM rail_section WHERE project_id=${alternateProject}; DELETE FROM rail_project WHERE id=${alternateProject};
    CREATE TEMPORARY TABLE class_ids AS SELECT activity_id FROM rail_activity WHERE project_id=${project};
    DELETE FROM user_ai_entitlement WHERE activity_id IN (SELECT activity_id FROM class_ids);
    DELETE FROM rail_training_attendance WHERE activity_id IN (SELECT activity_id FROM class_ids);
    DELETE FROM ai_benefit_claim WHERE activity_id IN (SELECT activity_id FROM class_ids);
    DELETE FROM rail_resource WHERE project_id=${project};
    DELETE FROM rail_activity WHERE project_id=${project};
    DELETE FROM ai_benefit_activity WHERE id IN (SELECT activity_id FROM class_ids);
    DELETE FROM rail_movement WHERE project_id=${project}; DELETE FROM rail_stock_day WHERE project_id=${project};
    DELETE FROM rail_stock WHERE project_id=${project}; DELETE FROM rail_depot_grant WHERE project_id=${project};
    DELETE FROM rail_depot WHERE project_id=${project}; DELETE FROM rail_person WHERE project_id=${project};
    DELETE FROM rail_section_role WHERE project_id=${project}; DELETE FROM rail_project_member WHERE project_id=${project};
    DELETE FROM rail_section WHERE project_id=${project}; DELETE FROM rail_project WHERE id=${project}; COMMIT;`)
}
async function model() {
  upstream=http.createServer(async(req,res)=>{
    let body=''
    for await(const chunk of req) body+=chunk
    lastPrompt=body
    res.writeHead(200,{'Content-Type':'text/event-stream'})
    const chunk=text=>'data: '+JSON.stringify({choices:[{delta:{content:text}}]})+'\n\n'
    const probe=body.match(/RAIL_(TIMEOUT|INTERRUPT|LOGOUT)_CHECK/)?.[1]
    res.write(chunk(probe ? '收到首段'+probe : '已读取授权汇总。'))
    const timer=setTimeout(()=>{
      res.end(chunk(probe ? '旧连接迟到片段'+probe : '说明结束。')+'data: [DONE]\n\n')
      timers.delete(timer)
    },probe ? 4000 : 900)
    timers.add(timer)
  })
  upstream.listen(0,'127.0.0.1')
  await once(upstream,'listening')
  modelPort=upstream.address().port
}
async function assertStreamStops(cookie,section,stopStream) {
  const path=section+'/ai/'+randomUUID()
  const life=AbortSignal.timeout(12000)
  const response=await fetch(base+path+'/connect',{headers:{Cookie:cookie},signal:life})
  assert.equal(response.status,200)
  const reader=response.body.getReader()
  ok(await api(cookie,path+'/send-question','POST',[{role:'user',content:'请解释调拨净量。'}]))
  let packets=''
  while (!packets.includes('已读取授权汇总。')) {
    const chunk=await reader.read()
    assert.equal(chunk.done,false)
    packets+=new TextDecoder().decode(chunk.value)
  }
  await stopStream(path)
  for (;;) {
    const chunk=await reader.read()
    if (chunk.done) break
    packets+=new TextDecoder().decode(chunk.value)
  }
  assert.doesNotMatch(packets,/说明结束。|\[DONE\]/)
}

// Use the very same Redis outage for the following feed, fallback ranking and seat reservation.
async function prepareOutage(member) {
  const {verifyUnavailableTraining}=require(path.resolve(process.env.RAIL_CASE_UI_DIR,'scripts/rail-training-acceptance.cjs'))
  const admin=await login('504')
  sql(`INSERT INTO rail_section_role VALUES(${project},12,504,'TRAINING_ADMIN',1)`)
  const classes=b+'/training/activities'
  const activity=ok(await api(admin,classes,'POST',{kind:'PRACTICAL',activityName:'故障恢复实训',capacity:7,
    eligibleRole:'MEMBER',beginTime:Date.now()-60000,endTime:Date.now()+3600000}))
  const seats=()=>sql('SELECT available_stock,total_stock FROM ai_benefit_activity WHERE id='+activity)
  const claims=()=>sql('SELECT count(*),coalesce(sum(claim_status=1 AND user_id=502 AND person_id='+id+'),0) FROM ai_benefit_claim WHERE activity_id='+activity)
  const offsets=()=>{
    const jars=path.join(process.env.KAFKA_HOME || 'D:/kafka','libs','*')
    const rows=execFileSync('java',['-Xmx160m','-cp',jars,'org.apache.kafka.tools.GetOffsetShell',
      '--bootstrap-server',broker,'--topic',tag],{encoding:'utf8',stdio:['ignore','pipe',log],timeout:35000,windowsHide:true})
    const partitions=rows.trim().split(/\r?\n/).filter(s=>s.startsWith(tag+':'))
    assert.ok(partitions.length>0)
    return partitions.reduce((n,row)=>n+Number(row.split(':').pop()),0)
  }
  const claim=()=>api(member,classes+'/'+activity+'/claim','POST')
  assert.equal(offsets(),0)
  assert.equal(seats(),'7\t7')
  return {
    async offline() {
      const [remaining,total]=seats().split('\t').map(Number)
      await verifyUnavailableTraining({appPort,uiPort,project,section:12,activity,title:'故障恢复实训',cookie:member,remaining,total,
        screenshot:path.join(dir,'redis-fallback.png')})
      assert.equal((await claim()).code,2107)
      assert.equal(offsets(),0)
      assert.equal(seats(),'7\t7')
      assert.equal(claims(),'0\t0')
    },
    async recovered() {
      // A fresh process has no reservation keys. Wait for the real scheduler before the single retry.
      await until(()=>redisCli('-n','14','GET','benefit:stock:'+activity)==='7','cold Redis seat warmup')
      ok(await claim())
      await until(()=>claims()==='1\t1','recovered seat owner')
      assert.equal(offsets(),1)
      assert.equal(seats(),'6\t7')
      assert.equal(redisCli('-n','14','GET','benefit:stock:'+activity),'6')
      console.log('PASS combined outage: claim 2107, 0 events and 0 seats used; restored member confirmed once, SQL and Redis 6/7')
    }
  }
}
async function run() {
  try {
    seed(); await model()
    redisPort=await freePort(); appPort=await freePort(); uiPort=await freePort()
    base='http://127.0.0.1:'+appPort+'/palm/bank'
    const withTraining=Boolean(process.env.RAIL_CASE_UI_DIR)
    await startRedis(); await startApp(withTraining,{warmup:withTraining})
    const clerk=await login('501'), member=await login('502'), west=await login('503'), director=await login('504')
    const get=(c,s,p)=>api(c,endpoint(s,p))
    const post=(c,s,p,data)=>api(c,endpoint(s,p),'POST',data)
    const asset=Number(sql('SELECT id FROM rail_resource WHERE project_id='+project))
    async function publish(c,s,title,extra={}) {
      ok(await post(c,s,'post/create-one',{title,content:title,richContent:title,...extra}))
      return ok(await get(c,s,'post/index-list')).result.find(p=>p.title===title).id
    }
    const first=await publish(member,b,'设备交接案例',{sectionId:12,resourceId:asset,activityId:id})
    const second=await publish(member,b,'班组复核案例')
    assert.match(first,/^\d{16,}$/)
    assert.equal(ok(await get(clerk,b,'post/'+first)).resourceId,asset)
    const response=await fetch(base+endpoint(b,'post/'+first+'/attachment'),{headers:{Cookie:clerk}})
    assert.equal(await response.text(),'%PDF-case')
    denied(await get(clerk,a,'post/'+first)); denied(await get(west,other,'post/'+first+'/attachment'))
    ok(await post(clerk,b,'zan-one-post',{postId:first}))
    const collect=ok(await post(clerk,b,'collect-one-post',{postId:first}))
    const comment=ok(await post(clerk,b,'comment',{postId:first,content:'请核对面积',commentType:'COMMENT'}))
    const reply=ok(await post(member,b,'comment-reply',{commentId:comment,content:'已经核对',commentType:'REPLY'}))
    denied(await post(west,other,'comment-reply',{commentId:comment,content:'test',commentType:'REPLY'}))
    denied(await get(west,other,'post/reply-list/'+comment))
    denied(await post(clerk,b,'delete-reply/'+reply))
    assert.equal(ok(await get(clerk,b,'post/collect-list')).totalSize,1)
    assert.equal(ok(await get(clerk,a,'post/collect-list')).totalSize,0)
    assert.equal(ok(await post(clerk,a,'post/interaction-states',[first,second])).length,1)
    assert.equal(ok(await post(clerk,b,'post/interaction-states',[first]))[0].commentCount,1)
    for(const [category,keyword,total] of [['people','Test Person',1],['cases','案例',2],['movements','SENSITIVE_LINE',1]]) {
      const result=ok(await api(director,b+'/search/'+category+'?q='+encodeURIComponent(keyword)+'&size=1'))
      assert.equal(result.totalSize,total); assert.equal(result.result.length,1)
      assert.equal(ok(await api(west,other+'/search/'+category+'?q='+encodeURIComponent(keyword))).totalSize,0)
    }
    console.log('PASS scoped case publication, linked class and download, interactions, parent checks and all three search totals')
    ok(await post(clerk,b,'follows/502'))
    const races=await Promise.all([post(clerk,b,'follows/503'),post(clerk,b,'follows/504')])
    assert.equal(races.filter(r=>r.code===0).length,1); ok(await post(clerk,b,'follows/502'))
    const alternate='/rail/projects/'+alternateProject+'/sections/12'
    const isolated=await publish(member,alternate,'隔离项目专属案例')
    assert.equal(ok(await get(clerk,b,'follows')).totalSize,2)
    assert.equal(ok(await get(clerk,alternate,'follows')).totalSize,0)
    ok(await post(clerk,alternate,'follows/502'))
    assert.equal(ok(await get(clerk,alternate,'follows')).totalSize,1)
    assert.equal(ok(await get(clerk,b,'follows')).totalSize,2)
    ok(await post(director,b,'follows/502'))
    assert.equal(ok(await get(clerk,b,'follows/504/common')).result[0].id,502)
    const feed=ok(await get(clerk,b,'feed/following?limit=1'))
    assert.equal(feed.hasMore,true)
    denied(await get(clerk,a,'feed/following?cursor='+encodeURIComponent(feed.nextCursor)))
    const seen=ok(await post(clerk,b,'post/'+first+'/effective-view'))
    assert.equal(seen.counted,true)
    assert.equal(ok(await post(clerk,b,'post/'+first+'/effective-view')).counted,false)
    assert.equal(ok(await post(member,b,'post/'+first+'/effective-view')).counted,false)
    const ranking=()=>get(clerk,b,'post/hot-list?range=daily').then(ok).then(r=>r.result.map(p=>[p.id,p.heatScore]))
    const before=await ranking()
    assert.ok(before.some(([key])=>key===first))
    const dailyKey=redisCli('-n','14','KEYS','rail:'+project+':community:post:hot:daily:*')
    assert.ok(dailyKey && !dailyKey.includes('\n'))
    redisCli('-n','14','DEL',dailyKey)
    assert.deepEqual(await ranking(),before)
    assert.ok(ok(await get(west,other,'post/hot-list?range=daily')).result.every(p=>p.id!==first))
    console.log('PASS concurrent follow cap, repeat follow, common authors, scoped cursor, daily view dedup and hot ranking')
    const facts=ok(await api(director,b+'/report/yesterday'))
    assert.deepEqual([facts.stock[0].transfers,Number(facts.stock[0].transferred),Number(facts.stock[0].transferNet),Number(facts.stock[0].closing)].map(Number),[1,12.5,0,120])
    assert.deepEqual([facts.training.registrations,facts.training.practicalAttendance,facts.training.dailyAttendance,facts.training.missingAttendance].map(Number),[1,1,0,0])
    const sources=(cookie,kind)=>api(cookie,b+'/report/yesterday/'+kind+'?date='+facts.date).then(ok)
    assert.equal((await sources(director,'stock')).rows[0].documentLine,'SENSITIVE_LINE')
    assert.equal((await sources(director,'training')).rows[0].personId,id)
    assert.equal((await sources(director,'claims')).rows.length,1)
    assert.equal((await sources(director,'pending')).rows.length,0)
    // Remove and restore only this test project's attendance to verify the positive reconciliation rule.
    sql('DELETE FROM rail_training_attendance WHERE activity_id='+id+' AND person_id='+id)
    assert.equal(ok(await api(director,b+'/report/yesterday')).training.missingAttendance,1)
    assert.equal((await sources(director,'pending')).rows[0].personId,id)
    sql(`INSERT INTO rail_training_attendance VALUES(${id},${id},CURDATE()-INTERVAL 1 DAY,'SENSITIVE_NOTE','通过',NULL,504,NOW())`)
    assert.equal(ok(await api(clerk,b+'/report/yesterday')).training.practicalAttendance,0)
    assert.equal(ok(await api(member,b+'/report/yesterday')).training.practicalAttendance,1)
    assert.equal((await sources(clerk,'stock')).rows.length,0)
    denied(await api(member,a+'/report/yesterday'))
    const quota=async()=>ok(await api(director,b+'/training/entitlements/me')).remainingQuota
    const stream=b+'/ai/'+randomUUID()
    denied(await api(director,stream+'/daily-reconciliation','POST')); assert.equal(await quota(),2)
    const abort=new AbortController()
    const connection=await fetch(base+stream+'/connect',{headers:{Cookie:director},signal:AbortSignal.any([abort.signal,AbortSignal.timeout(15000)])})
    const reader=connection.body.getReader()
    ok(await api(director,stream+'/daily-reconciliation','POST'))
    let events=''
    while(!events.includes('[DONE]')) { const item=await reader.read(); assert.equal(item.done,false); events+=new TextDecoder().decode(item.value) }
    assert.match(events,/授权汇总/); assert.equal(await quota(),1)
    assert.match(lastPrompt,/12\.5/); assert.doesNotMatch(lastPrompt,/SENSITIVE|Test Person|13900000|sample\.pdf/)
    ok(await api(director,stream+'/un-connect','POST')); abort.abort()
    console.log('PASS Beijing yesterday, distinct transfer 12.50, net zero, balance 120, registration and attendance 1, local SSE and quota 2 to 1')
    const allowance=process.env.RAIL_CASE_UI_DIR ? 7 : 3
    sql(`INSERT INTO user_ai_entitlement(id,activity_id,user_id,total_quota) VALUES(${id+1},${id+1},501,${allowance})`)
    if(process.env.RAIL_CASE_UI_DIR) {
      const child=spawn(process.execPath,['scripts/rail-cases-acceptance.cjs'],{cwd:process.env.RAIL_CASE_UI_DIR,
        env:{...process.env,RAIL_CASE_UI_PORT:String(uiPort),RAIL_CASE_APP:String(appPort),RAIL_CASE_PROJECT:String(project)},stdio:'inherit',windowsHide:true})
      assert.equal((await once(child,'exit'))[0],0)
    }
    const tester=await login('501')
    assert.equal(ok(await api(tester,b+'/training/entitlements/me')).remainingQuota,3)
    await assertStreamStops(tester,b,path=>api(tester,path+'/un-connect','POST').then(ok))
    await assertStreamStops(tester,b,()=>api(tester,'/user/logout','POST').then(ok))
    const renewed=await login('501'), author=await login('502')
    await assertStreamStops(renewed,b,()=>sql('UPDATE rail_section_role SET active=0 WHERE user_id=501 AND section_id=12 AND project_id='+project))
    sql('UPDATE rail_section_role SET active=1 WHERE user_id=501 AND section_id=12 AND project_id='+project)
    assert.equal(ok(await api(renewed,b+'/training/entitlements/me')).remainingQuota,0)
    console.log('PASS ordinary questions, explicit cancellation, logout and mid-stream role revocation')

    const training=process.env.RAIL_CASE_UI_DIR ? await prepareOutage(author) : null
    await stop(redis)
    const next=ok(await get(renewed,b,'feed/following?limit=1&cursor='+encodeURIComponent(feed.nextCursor)))
    assert.equal(next.result.length,1)
    assert.deepEqual([...feed.result,...next.result].map(r=>r.id).sort(),[first,second].sort())
    const fallback=async (scope,ids)=>{
      const {result}=ok(await get(renewed,scope,'post/hot-list?range=weekly'))
      assert.deepEqual(result.map(row=>row.id).sort(),ids.sort())
      assert.ok(result.every(row=>row.heatScore===0))
    }
    await fallback(b,[first,second])
    await fallback(a,[second])
    await fallback(alternate,[isolated])
    console.log('PASS Redis offline, cursor returned 2 distinct cases, SQL fallback B=2 A=1 isolated=1, all scores zero')
    await training?.offline()
    await startRedis()
    await training?.recovered()
    ok(await post(author,b,'delete-reply/'+reply)); ok(await post(renewed,b,'delete-comment/'+comment))
    ok(await post(renewed,b,'un-collect-one-post/'+collect,{postId:first})); ok(await post(renewed,b,'un-zan-one-post',{postId:first}))
    ok(await api(author,endpoint(b,'post/'+first),'DELETE'))
    denied(await get(renewed,b,'post/'+first))
    assert.equal(ok(await post(renewed,b,'post/interaction-states',[first])).length,0)
    assert.ok(ok(await get(renewed,b,'feed/following')).result.every(p=>p.id!==first))
    assert.ok(ok(await get(renewed,b,'post/hot-list?range=daily')).result.every(p=>p.id!==first))
    sql('UPDATE rail_project_member SET active=0 WHERE project_id='+project+' AND user_id=502')
    assert.equal(ok(await get(renewed,b,'feed/following')).result.length,0)
    denied(await get(author,b,'post/'+second))
    console.log('PASS real Redis outage, cursor continuation, fallback ranking, withdrawal and member revocation')
  } finally {
    await stop(app); await stop(redis)
    for (const timer of timers) clearTimeout(timer)
    if (upstream) { upstream.closeAllConnections(); upstream.close() }
    if (seeded) cleanup()
    fs.closeSync(log)
  }
}
async function coreFixture(work, live) {
  let tomorrow
  try {
    seed(true); await model()
    redisPort=await freePort(); appPort=await freePort(); uiPort=await freePort()
    base='http://127.0.0.1:'+appPort+'/palm/bank'
    await startRedis(); await startApp(true)
    const nextPort=await freePort()
    tomorrow=await startApp(false,{port:nextPort,tomorrow:true,live})
    await work({dir,project,id,appPort,nextPort,uiPort,broker,tag,sql,until,redisCli,log,freePort})
  } finally {
    await stop(tomorrow); await stop(app); await stop(redis)
    for (const timer of timers) clearTimeout(timer)
    if (upstream) { upstream.closeAllConnections(); upstream.close() }
    if (seeded) cleanup()
    fs.closeSync(log)
  }
}
module.exports={coreFixture}
if (require.main===module) run().catch(error=>{console.error(error);process.exitCode=1})
