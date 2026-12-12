// Exercises real Redis loss, paused Kafka consumption, replay and DLT on private loopback fixtures.
const assert = require('node:assert/strict')
const fs = require('node:fs')
const path = require('node:path')
const net = require('node:net')
const { once } = require('node:events')
const { randomInt } = require('node:crypto')
const { execFileSync, spawn } = require('node:child_process')
const { setTimeout: wait } = require('node:timers/promises')
const port = Number(process.env.RAIL_DB_PORT)
assert.ok(Number.isInteger(port) && port > 0 && process.env.RAIL_DB_PASSWORD)
const project = randomInt(1000000,90000000)
const topic = 'railway-it-' + project
let broker = process.env.RAIL_TEST_KAFKA || '127.0.0.1:19092'
const ownBroker = process.env.RAIL_IT_OWN_BROKER === '1'
assert.match(broker,/^127\.0\.0\.1:\d+$/)
const dir = fs.mkdtempSync(path.resolve('target/rail-recovery-'))
const log = fs.openSync(path.join(dir,'process.log'),'a')
const jars = path.join(process.env.KAFKA_HOME || 'D:/kafka','libs','*')
const childOptions = { windowsHide:true,stdio:['ignore',log,log] }
const sql = input => execFileSync('mysql',['-h','127.0.0.1','-P',String(port),'-u',process.env.RAIL_DB_USERNAME || 'railway_app',
  '--batch','--skip-column-names','railway_demo'],{input,encoding:'utf8',windowsHide:true,
  env:{...process.env,MYSQL_PWD:process.env.RAIL_DB_PASSWORD}}).trim()
function kafka(tool,args,input) {
  return execFileSync('java',['-Xmx160m','-cp',jars,tool,...args],{input,encoding:'utf8',windowsHide:true,
    stdio:['pipe','pipe',log],timeout:35000}).trim()
}
function offsets(name) {
  const rows = kafka('org.apache.kafka.tools.GetOffsetShell',['--bootstrap-server',broker,'--topic',name])
  assert.ok(rows.includes(name+':'))
  return rows.split(/\r?\n/).reduce((sum,line)=>sum+Number(line.split(':').pop()),0)
}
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
let redis,app,kraft,redisPort,appPort,base,root,seeded=false
async function startBroker(initialize) {
  const config=path.join(dir,'broker.properties')
  if (initialize) {
    const port=await freePort()
    broker='127.0.0.1:'+port
    const controller='127.0.0.1:'+await freePort()
    fs.writeFileSync(config,['process.roles=broker,controller','node.id=1','controller.quorum.voters=1@'+controller,
      'listeners=PLAINTEXT://'+broker+',CONTROLLER://'+controller,'advertised.listeners=PLAINTEXT://'+broker,
      'controller.listener.names=CONTROLLER','listener.security.protocol.map=PLAINTEXT:PLAINTEXT,CONTROLLER:PLAINTEXT',
      'log.dirs='+path.join(dir,'kraft').replaceAll('\\','/'),'num.partitions=3','offsets.topic.replication.factor=1',
      'transaction.state.log.replication.factor=1','transaction.state.log.min.isr=1'].join('\n'))
    const cluster=kafka('kafka.tools.StorageTool',['random-uuid'])
    kafka('kafka.tools.StorageTool',['format','-t',cluster,'-c',config])
  }
  kraft=spawn('java',['-Xmx280m','-cp',jars,'kafka.Kafka',config],childOptions)
  await until(async()=>{
    if (kraft.exitCode !== null) throw new Error('Private Kafka exited; '+dir)
    return new Promise(resolve=>{
      const socket=net.connect(Number(broker.split(':')[1]),'127.0.0.1')
      socket.once('error',()=>resolve(false))
      socket.once('connect',()=>{socket.destroy();resolve(true)})
    })
  },'private Kafka')
}
function redisCli(...args) { return execFileSync('redis-cli',['-h','127.0.0.1','-p',String(redisPort),...args],{encoding:'utf8',windowsHide:true,stdio:['ignore','pipe',log]}).trim() }
async function startRedis() {
  redis=spawn('redis-server',['--bind','127.0.0.1','--port',String(redisPort),'--dir',dir,'--dbfilename','test.rdb'],childOptions)
  await until(()=>{ try { return redisCli('PING')==='PONG' } catch { return false } },'private Redis')
}
async function startApp(enabled) {
  const config=JSON.stringify({singleServerConfig:{address:'redis://127.0.0.1:'+redisPort,database:14,
    timeout:1000,retryAttempts:1,retryInterval:150,connectionMinimumIdleSize:2,connectionPoolSize:8},threads:2,nettyThreads:4})
  app=spawn('java',['-Xmx400m','-Dfile.encoding=UTF-8','-jar','palm-bank-life-web/target/palm-bank-life-web.jar',
    '--spring.profiles.active=railway','--server.port='+appPort,'--spring.redis.redisson.config='+config,
    '--spring.kafka.bootstrap-servers='+broker,'--benefit.kafka.bootstrap-servers='+broker,
    '--spring.kafka.listener.auto-startup='+enabled,'--benefit.kafka.topic='+topic,
    '--benefit.kafka.dlt-topic='+topic+'.DLT','--benefit.kafka.group-id='+topic+'-issuer',
    '--benefit.kafka.retry-backoff-millis=150','--benefit.cache.warmup-enabled=false',
    '--trade.board.refresh-enabled=false'],childOptions)
  await until(async()=>{ if (app.exitCode !== null) throw new Error('Application exited; '+dir)
    try { return (await fetch(base+'/rail/scopes')).ok } catch { return false } },'test API')
}
async function login(id) {
  const res=await fetch(base+'/user/login',{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({phone:'13900000'+id,password:'RailDemo2026!'})})
  assert.equal((await res.json()).code,0)
  return res.headers.get('set-cookie').split(';')[0]
}
async function api(url,cookie,method='GET',body) {
  return (await fetch(root+url,{method,headers:{Cookie:cookie,'Content-Type':'application/json'},body:body && JSON.stringify(body)})).json()
}
const ok = result => {assert.equal(result.code,0,result.msg);return result.data}
async function run() {
  redisPort=await freePort(); appPort=await freePort()
  base='http://127.0.0.1:'+appPort+'/palm/bank'
  root=base+'/rail/projects/'+project+'/sections/1/training'
  try {
    if (ownBroker) await startBroker(true)
    await startRedis(); await startApp(false)
    sql(`START TRANSACTION; INSERT INTO rail_project(id,name) VALUES(${project},'${topic}');
      INSERT INTO rail_section VALUES(${project},1,'IT');
      INSERT INTO rail_project_member(project_id,user_id) VALUES(${project},502),(${project},504);
      INSERT INTO rail_section_role VALUES(${project},1,502,'MEMBER',1),(${project},1,504,'TRAINING_ADMIN',1),(${project},1,504,'SAFETY_DIRECTOR',1);
      INSERT INTO rail_person(project_id,section_id,user_id,person_no,person_type,name) VALUES
        (${project},1,502,'01','LABOUR','member'),(${project},1,504,'02','MANAGEMENT','admin'),
        (${project},1,NULL,'03','LABOUR','offline'); COMMIT;`)
    seeded=true
    const member=await login(502),admin=await login(504)
    async function create(role,capacity=1) {
      return ok(await api('/activities',admin,'POST',{activityName:'Recovery IT',kind:'PRACTICAL',eligibleRole:role,
        capacity,beginTime:Date.now()-60000,endTime:Date.now()+3600000}))
    }
    const daily=ok(await api('/activities',admin,'POST',{kind:'DAILY',activityName:'Offline IT',
      beginTime:Date.now()-60000,endTime:Date.now()+3600000}))
    const people=ok(await api('/activities/'+daily+'/people',admin))
    const offline=people.find(p=>p.personNo==='03')
    const office=people.find(p=>p.personNo==='02')
    const mark={people:[office.id,offline.id],day:new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Shanghai'}).format(new Date()),
      content:'线下交底',grade:'合格'}
    ok(await api('/activities/'+daily+'/attendance',admin,'POST',mark))
    ok(await api('/activities/'+daily+'/attendance',admin,'POST',{...mark,people:[offline.id],grade:'优秀'}))
    const history=ok(await api('/people/'+offline.id,admin))
    assert.equal(history.length,1);assert.equal(history[0].grade,'优秀');assert.equal(history[0].recordedBy,504)
    const good=await create('MEMBER'),bad=await create('TRAINING_ADMIN'),compensated=await create('MEMBER')
    const settings = ok(await api('/activities',admin)).find(a=>a.id===good)
    const edit = { ...settings, activityName:'变更后的实训', status:2 }
    ok(await api('/activities/'+good,admin,'PUT',edit))
    assert.notEqual((await api('/activities/'+good,admin,'PUT',edit)).code,0)
    assert.notEqual((await api('/activities/'+good+'/claim',member,'POST')).code,0)
    const closed = ok(await api('/activities',admin)).find(a=>a.id===good)
    ok(await api('/activities/'+good,admin,'PUT',{...closed,status:1}))
    assert.equal(ok(await api('/activities/'+good,member)).activityName,'变更后的实训')
    assert.equal(offsets(topic),0)
    const ended=once(redis,'exit');redisCli('SHUTDOWN','SAVE');await ended
    if (process.env.RAIL_CASE_UI_DIR) {
      const {verifyUnavailableTraining}=require(path.resolve(process.env.RAIL_CASE_UI_DIR,'scripts/rail-training-acceptance.cjs'))
      const [remaining,total]=sql('select available_stock,total_stock from ai_benefit_activity where id='+good).split('\t').map(Number)
      await verifyUnavailableTraining({appPort,uiPort:await freePort(),project,section:1,activity:good,title:edit.activityName,cookie:member,remaining,total,
        screenshot:path.join(dir,'redis-fallback.png')})
    }
    assert.equal(ok(await api('/activities/'+good,member)).displayStock,1)
    assert.equal((await api('/activities/'+good+'/claim',member,'POST')).code,2107)
    assert.equal(offsets(topic),0)
    assert.equal(sql('select available_stock from ai_benefit_activity where id='+good),'1')
    assert.equal(sql('select count(*) from ai_benefit_claim where activity_id='+good),'0')
    await startRedis()
    await until(async()=>{const r=await api('/activities/'+good+'/claim',member,'POST')
      if (r.code===2107) return false
      ok(r);return true},'claim after Redis recovery')
    ok(await api('/activities/'+bad+'/claim',admin,'POST'))
    const returned=ok(await api('/activities/'+compensated+'/claim',member,'POST'))
    const lua=path.resolve('palm-bank-life-service/src/main/resources/lua/benefit_claim_compensate.lua')
    function compensate() {
      return redisCli('-n','14','--eval',lua,'benefit:stock:'+compensated,'benefit:claimed:'+compensated,
        'benefit:claim:status:'+returned.eventId,',',returned.eventId,String(compensated),'502','KAFKA_SEND_FAILED')
    }
    assert.equal(compensate(),'0');assert.equal(compensate(),'2')
    assert.equal(redisCli('-n','14','GET','benefit:stock:'+compensated),'1')
    assert.equal(offsets(topic),3)
    assert.equal(ok(await api('/claims/activity/'+good,member)).status,'PROCESSING')
    assert.equal(sql('select count(*) from ai_benefit_claim where activity_id in ('+good+','+bad+')'),'0')
    const rows=kafka('org.apache.kafka.tools.consumer.ConsoleConsumer',['--bootstrap-server',broker,'--topic',topic,
      '--from-beginning','--max-messages','3','--timeout-ms','15000']).split(/\r?\n/).map(line=>JSON.parse(line))
    const success=rows.find(r=>r.activityId===good),failed=rows.find(r=>r.activityId===bad)
    assert.equal(success.schemaVersion,2);assert.equal(success.activityKind,'PRACTICAL')
    assert.deepEqual(JSON.parse(redisCli('-n','14','HGET','benefit:claim:status:'+success.eventId,'envelope')),success)
    const pendingReport=execFileSync('pwsh',['-NoProfile','-File','docs/railway-demo/list-training-pending.ps1',
      '-ActivityId',String(good),'-Minutes','0','-RedisPort',String(redisPort)],{encoding:'utf8',windowsHide:true})
    assert.ok(pendingReport.includes(success.eventId))
    const roleUpdate = active=>sql(`update rail_section_role set active=${active} where project_id=${project} and user_id=504 and role_code='TRAINING_ADMIN'`)
    roleUpdate(0)
    await stop(app); await startApp(true)
    await until(async()=>ok(await api('/claims/activity/'+good,member)).status==='SUCCESS','backlog confirmed')
    await until(async()=>ok(await api('/claims/activity/'+bad,admin)).status==='FAILED','revoked applicant in DLT')
    await until(()=>offsets(topic+'.DLT')===2,'revocation and returned-seat DLT')
    assert.equal(sql('select count(*) from ai_benefit_claim where activity_id='+compensated),'0')
    ok(await api('/activities/'+compensated+'/claim',member,'POST'))
    await until(async()=>ok(await api('/claims/activity/'+compensated,member)).status==='SUCCESS','new reservation after compensation')
    assert.equal(sql('select available_stock from ai_benefit_activity where id='+bad),'1')
    const replay = events=>kafka('kafka.tools.ConsoleProducer',['--bootstrap-server',broker,'--topic',topic,
      '--producer-property','acks=all'],events.map(e=>JSON.stringify(e)).join('\n')+'\n')
    roleUpdate(1); replay([...Array(10).fill(success),failed])
    await until(async()=>ok(await api('/claims/activity/'+bad,admin)).status==='SUCCESS','retained seat replay')
    // Wait for all three partitions to commit through the last replay.
    await until(()=> {
      const description=kafka('org.apache.kafka.tools.consumer.group.ConsumerGroupCommand',
        ['--bootstrap-server',broker,'--group',topic+'-issuer','--describe'])
      const lines=description.trim().split(/\r?\n/).filter(x=>x.trim().startsWith(topic+'-issuer'))
      return lines.length===3 && lines.every(line=>{
        const [, , , committed, end, lag] = line.trim().split(/\s+/)
        return lag==='0' || (committed==='-' && end==='0')
      })
    },'replay offsets committed')
    assert.equal(sql(`select count(*),count(distinct person_id),sum(claim_status) from ai_benefit_claim where activity_id in (${good},${bad})`),'2\t2\t2')
    assert.equal(sql(`select sum(available_stock) from ai_benefit_activity where id in (${good},${bad})`),'0')
    assert.equal(sql(`select count(*) from user_ai_entitlement where activity_id in (${good},${bad})`),'0')
    // Leave more seats than requests, so selling out cannot mask duplicate reservations.
    const concurrent=await create('MEMBER',40)
    const before=offsets(topic), deadBefore=offsets(topic+'.DLT')
    const responses=await Promise.all(Array.from({length:32},()=>api('/activities/'+concurrent+'/claim',member,'POST')))
    const accepted=responses.filter(r=>r.code===0)
    assert.equal(accepted.length,1)
    assert.equal(responses.filter(r=>r.code===2106).length,31)
    const eventId=accepted[0].data.eventId
    assert.match(String(eventId),/^\d+$/)
    await until(async()=>ok(await api('/claims/activity/'+concurrent,member))?.status==='SUCCESS','concurrent reservation')
    assert.equal(offsets(topic)-before,1)
    assert.equal(offsets(topic+'.DLT'),deadBefore)
    assert.equal(redisCli('-n','14','GET','benefit:stock:'+concurrent),'39')
    assert.equal(redisCli('-n','14','SCARD','benefit:claimed:'+concurrent),'1')
    assert.equal(redisCli('-n','14','SISMEMBER','benefit:claimed:'+concurrent,'502'),'1')
    assert.equal(sql('select available_stock from ai_benefit_activity where id='+concurrent),'39')
    assert.equal(sql(`select count(*),sum(claim_status=1 and user_id=502 and event_id='${eventId}'
      and person_id=(select id from rail_person where project_id=${project} and section_id=1 and user_id=502))
      from ai_benefit_claim where activity_id=${concurrent}`),'1\t1')
    assert.equal(sql('select count(*) from user_ai_entitlement where activity_id='+concurrent),'0')
    assert.equal(sql('select count(*) from rail_training_attendance where activity_id='+concurrent),'0')
    console.log('PASS same session 32 HTTP claims: 1 accepted, 31 duplicate, 1 Kafka event, Redis and SQL 39/40, correct person, no attendance or AI credit')
    if (ownBroker) {
      const delayed=await create('MEMBER')
      await stop(kraft)
      const submission=api('/activities/'+delayed+'/claim',member,'POST')
      await until(async()=>ok(await api('/claims/activity/'+delayed,member))?.status==='PROCESSING','pending during broker outage')
      await wait(3500)
      assert.equal(ok(await api('/claims/activity/'+delayed,member)).status,'PROCESSING')
      assert.equal(sql('select count(*) from ai_benefit_claim where activity_id='+delayed),'0')
      await startBroker(false)
      const receipt=ok(await submission)
      await until(async()=>ok(await api('/claims/'+receipt.eventId,member)).status==='SUCCESS','broker restart')
      assert.equal(sql('select count(*) from ai_benefit_claim where activity_id='+delayed+' and claim_status=1'),'1')
      assert.equal(sql('select available_stock from ai_benefit_activity where id='+delayed),'0')
      console.log('PASS private Kafka broker stopped, processing and 0 DB claims during outage, exactly 1 confirmation after restart')
    }
    console.log('PASS Redis loss: MySQL detail, 0 Kafka events, 0 seats consumed; restored claim confirmed')
    console.log('PASS versioned settings, paused consumer, revoke before commit, DLT, retained-seat replay, 10 identical redeliveries')
    console.log('PASS duplicate compensation returns one seat, compensated event ignored, fresh application confirmed')
  } finally {
    await stop(app); await stop(redis); await stop(kraft)
    if (seeded) {
      assert.equal(sql('select name from rail_project where id='+project),topic)
      sql(`START TRANSACTION; CREATE TEMPORARY TABLE test_classes AS SELECT activity_id FROM rail_activity WHERE project_id=${project};
        DELETE FROM rail_training_attendance WHERE activity_id IN (SELECT activity_id FROM test_classes);
        DELETE FROM ai_benefit_claim WHERE activity_id IN (SELECT activity_id FROM test_classes);
        DELETE FROM rail_activity WHERE project_id=${project};
        DELETE FROM ai_benefit_activity WHERE id IN (SELECT activity_id FROM test_classes);
        DELETE FROM rail_person WHERE project_id=${project}; DELETE FROM rail_section_role WHERE project_id=${project};
        DELETE FROM rail_project_member WHERE project_id=${project}; DELETE FROM rail_section WHERE project_id=${project};
        DELETE FROM rail_project WHERE id=${project}; COMMIT;`)
    }
    fs.closeSync(log)
  }
}
run().catch(error=>{console.error(error);process.exitCode=1})
