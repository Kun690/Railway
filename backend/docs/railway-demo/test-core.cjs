const assert=require('node:assert/strict')
const path=require('node:path')
const http=require('node:http')
const {once}=require('node:events')
const {execFileSync}=require('node:child_process')
const {coreFixture}=require('./test-cases-report.cjs')
const live=process.argv.includes('--live-model')

async function verify(f) {
  const {appPort,nextPort,sql,project,id,tag}=f
  console.log('Isolated run '+f.dir)
  const clients=new Map(), seen=new Set()
  const streamNodes=new Map()
  let tomorrow=false
  const gateway=http.createServer((req,res)=>{
    let port=appPort
    if(tomorrow) {
      const session=(req.headers.cookie||'').match(/(?:^|;\s*)railway-demo-token=([^;]+)/)?.[1]
      if(session) {
        if(!clients.has(session)) clients.set(session,clients.size%2===0 ? nextPort : appPort)
        port=clients.get(session)
        seen.add(port)
      }
    }
    const stream=req.url.match(/\/ai\/([\w-]+)\/(connect|daily-reconciliation)$/)
    if(stream) {
      if(!streamNodes.has(stream[1])) streamNodes.set(stream[1],{})
      streamNodes.get(stream[1])[stream[2]]=port
    }
    const upstream=http.request({hostname:'127.0.0.1',port,path:req.url,method:req.method,headers:req.headers},r=>{
      res.writeHead(r.statusCode,r.headers);r.pipe(res)
    })
    upstream.on('error',()=>{if(!res.headersSent) res.writeHead(502);res.end()})
    res.on('close',()=>upstream.destroy())
    req.pipe(upstream)
  })
  gateway.listen(0,'127.0.0.1')
  await once(gateway,'listening')
  const args=['--bootstrap-server',f.broker]
  function kafka(tool,kargs,input) {
    return execFileSync('java',['-Xmx160m','-cp',path.join(process.env.KAFKA_HOME||'D:/kafka','libs','*'),tool,...kargs],
      {input,encoding:'utf8',timeout:40000,windowsHide:true,stdio:['pipe','pipe',f.log]}).trim()
  }
  async function replay(eventId) {
    const original=kafka('org.apache.kafka.tools.consumer.ConsoleConsumer',[...args,'--topic',tag,'--from-beginning','--max-messages','1','--timeout-ms','15000'])
    assert.equal(JSON.parse(original).eventId,eventId)
    kafka('kafka.tools.ConsoleProducer',[...args,'--topic',tag,'--producer-property','acks=all'],Array(10).fill(original).join('\n')+'\n')
    await f.until(()=>{
      const rows=kafka('org.apache.kafka.tools.consumer.group.ConsumerGroupCommand',[...args,'--group',tag+'-issuer','--describe'])
        .split(/\r?\n/).filter(s=>s.trim().startsWith(tag+'-issuer')).map(s=>s.trim().split(/\s+/))
      return rows.reduce((n,r)=>n+Number(r[4]),0)===11 && rows.every(r=>r[5]==='0' || (r[3]==='-' && r[4]==='0'))
    },'eleven deliveries committed')
    assert.equal(sql('SELECT COUNT(*) FROM ai_benefit_claim WHERE claim_status=1 AND activity_id='+id),'1')
    assert.equal(sql('SELECT available_stock FROM ai_benefit_activity WHERE id='+id),'0')
  }
  const workers=()=>f.redisCli('-n','14','KEYS','rail:snowflake:1:worker:*').split(/\r?\n/).sort()
  const durable=()=>sql(`SELECT request_no,business_time,quantity FROM rail_movement WHERE project_id=${project} ORDER BY request_no;
    SELECT event_id,occurred_at FROM ai_benefit_claim WHERE activity_id=${id};
    SELECT activity_id,person_id,training_date FROM rail_training_attendance WHERE activity_id=${id};`)
  let before, verifyOwnerChange
  async function advance(director,clerk,postId) {
    before=durable()
    const keys=workers()
    assert.equal(keys.length,2)
    assert.notEqual(f.redisCli('-n','14','GET',keys[0]),f.redisCli('-n','14','GET',keys[1]))
    tomorrow=true
    const base='/palm/bank/rail/projects/'+project+'/sections/12/community'
    const response=await director.request.post(base+'/post/create-one',{data:{title:'节点核验',content:'节点核验',richContent:'节点核验'}})
    assert.equal((await response.json()).code,0)
    const rows=(await (await clerk.request.get(base+'/post/index-list')).json()).data.result
    const second=rows.find(r=>r.title==='节点核验').id
    const slot=s=>Number((BigInt(s)>>12n)&63n)
    assert.notEqual(slot(postId),slot(second))
    assert.deepEqual(new Set([slot(postId),slot(second)]),new Set(keys.map(k=>Number(k.split(':').pop()))))
    assert.equal(seen.size,2)
    verifyOwnerChange=async()=>{
      const oldKey='rail:snowflake:1:worker:'+slot(postId)
      const cli=(...args)=>f.redisCli('-n','14',...args)
      const publish=()=>clerk.request.post(base+'/post/create-one',{data:{title:'机器号恢复',content:'机器号恢复',richContent:'机器号恢复'}})
      cli('SET',oldKey,'other-test-owner','EX','60')
      assert.notEqual((await (await publish()).json()).code,0)
      assert.equal(cli('GET',oldKey),'other-test-owner')
      assert.equal(sql("SELECT COUNT(*) FROM community_post WHERE project_id="+project+" AND title='机器号恢复'"),'0')
      cli('DEL',oldKey)
      assert.equal((await (await publish()).json()).code,0)
      assert.equal(sql("SELECT COUNT(*) FROM community_post WHERE project_id="+project+" AND title='机器号恢复'"),'1')
    }
    console.log('PASS two JVMs, two Redis owners and Snowflake worker bits '+slot(postId)+'/'+slot(second))
  }
  try {
    const ui=require(path.resolve(process.env.RAIL_CASE_UI_DIR,'scripts/rail-core-acceptance.cjs'))
    await ui({...f,live,replay,advance,checkLease:()=>verifyOwnerChange(),proxyPort:gateway.address().port})
    assert.equal(durable(),before)
    assert.ok([...streamNodes.values()].some(s=>s.connect===nextPort && s['daily-reconciliation']===nextPort))
    assert.equal(sql('SELECT total_quota-used_quota FROM user_ai_entitlement WHERE activity_id='+(id+1)),'1')
    assert.equal(sql('SELECT SUM(quantity) FROM rail_stock WHERE project_id='+project),'120.00')
    require('node:fs').writeFileSync(path.join(f.dir,'ledger-evidence.txt'),before+'\n'+
      sql(`SELECT id,quantity FROM rail_stock WHERE project_id=${project} ORDER BY id;
        SELECT total_quota,used_quota FROM user_ai_entitlement WHERE activity_id=${id+1};`))
    console.log('PASS sticky SSE GET/POST, unchanged dated facts and terminal SQL totals')
  } finally { gateway.closeAllConnections(); await new Promise(resolve=>gateway.close(resolve)) }
}
coreFixture(verify,live).catch(e=>{console.error(e);process.exitCode=1})
