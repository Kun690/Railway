// Local railway_demo. Use 2000 permits/sec for contention, or 2/minute with --limited.
const assert = require('node:assert/strict')
const { randomInt, randomUUID } = require('node:crypto')
const { execFileSync } = require('node:child_process')
const { setTimeout: wait } = require('node:timers/promises')
const project = randomInt(1000000,90000000)
const tag = randomUUID().replaceAll('-', '')
const port = Number(process.env.RAIL_DB_PORT)
assert.ok(Number.isInteger(port) && port > 0 && process.env.RAIL_DB_PASSWORD)
const args = ['--default-character-set=utf8mb4','-h','127.0.0.1','-P',String(port),'-u',
  process.env.RAIL_DB_USERNAME || 'railway_app','--batch','--skip-column-names','railway_demo']
const sql = input => execFileSync('mysql',args,{ input, encoding:'utf8',windowsHide:true,
  env:{ ...process.env,MYSQL_PWD:process.env.RAIL_DB_PASSWORD } }).trim()
const apiPort=Number(process.env.RAIL_TEST_API_PORT || 18086)
assert.ok(Number.isInteger(apiPort) && apiPort>0 && apiPort<=65535)
const limited=process.argv.includes('--limited')
const base = 'http://127.0.0.1:'+apiPort+'/palm/bank'
const root = base + '/rail/projects/' + project + '/sections/1/training'
async function post(url,cookie,body) {
  const response = await fetch(url,{ method:'POST',headers:{ Cookie:cookie,'Content-Type':'application/json' },
    body: body && JSON.stringify(body) })
  assert.equal(response.status,200)
  return response.json()
}

async function run() {
  const login = await fetch(base + '/user/login',{ method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({phone:'13900000504',password:'RailDemo2026!'}) })
  assert.equal((await login.json()).code,0)
  const admin = login.headers.get('set-cookie').split(';')[0]
  sql(`START TRANSACTION;
    INSERT INTO rail_project(id,name) VALUES(${project},'seat-it-${tag}');
    INSERT INTO rail_section VALUES(${project},1,'Training');
    INSERT INTO rail_project_member(project_id,user_id) VALUES(${project},504);
    INSERT INTO rail_section_role VALUES(${project},1,504,'TRAINING_ADMIN',1);
    CREATE TEMPORARY TABLE applicants(n INT PRIMARY KEY);
    INSERT INTO applicants WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<1000) SELECT n FROM seq;
    INSERT INTO user(phone,nickname,password) SELECT CONCAT('${project}-',n),'Seat IT','!' FROM applicants;
    INSERT INTO user_token(user_id,token,platform,expire_time) SELECT u.id,CONCAT('${tag}',n),1,NOW()+INTERVAL 15 MINUTE
      FROM applicants JOIN user u ON u.phone=CONCAT('${project}-',n);
    INSERT INTO rail_project_member(project_id,user_id) SELECT ${project},user_id FROM user_token WHERE token LIKE '${tag}%';
    INSERT INTO rail_section_role SELECT ${project},1,user_id,'MEMBER',1 FROM user_token WHERE token LIKE '${tag}%';
    INSERT INTO rail_person(project_id,section_id,person_no,person_type,name,user_id)
      SELECT ${project},1,CAST(user_id AS CHAR),'LABOUR','Seat IT',user_id FROM user_token WHERE token LIKE '${tag}%';
    COMMIT;`)
  let id
  try {
    const created = await post(root + '/activities',admin,{ kind:'PRACTICAL',activityName:'1000 争 100 席',
      capacity:100,eligibleRole:'MEMBER',beginTime:Date.now()-60000,endTime:Date.now()+3600000 })
    assert.equal(created.code,0,created.msg); id = Number(created.data)
    const codes = {}; let next = 2
    async function enter(n) {
      const result=await post(root+'/activities/'+id+'/claim','railway-demo-token='+tag+n)
      codes[result.code]=(codes[result.code] || 0)+1
      return result.code
    }
    assert.equal(await enter(1),0)
    assert.equal(await enter(1),2106)
    async function worker() {
      while (next <= 1000) {
        await enter(next++)
      }
    }
    await Promise.all(Array.from({length:48},worker))
    console.log('HTTP results',codes)
    assert.deepEqual(codes,limited ? {0:1,2106:1,2101:999} : {0:100,2106:1,2105:900})
    const facts = () => sql(`SELECT available_stock,
      (SELECT COUNT(*) FROM ai_benefit_claim WHERE activity_id=${id} AND claim_status=1),
      (SELECT COUNT(DISTINCT person_id) FROM ai_benefit_claim WHERE activity_id=${id}),
      (SELECT COUNT(*) FROM rail_training_attendance WHERE activity_id=${id}),
      (SELECT COUNT(*) FROM user_ai_entitlement WHERE activity_id=${id})
      FROM ai_benefit_activity WHERE id=${id}`)
    const accepted=limited ? 1 : 100
    const expected=[100-accepted,accepted,accepted,0,0].join('\t')
    for (let i=0; i<120 && facts()!==expected; i++) await wait(500)
    assert.equal(facts(),expected)
    console.log('PASS',{accepted,remaining:100-accepted,attendance:0,aiGrants:0})
  } finally {
    assert.equal(sql('SELECT name FROM rail_project WHERE id='+project),'seat-it-'+tag)
    sql(`START TRANSACTION;
      CREATE TEMPORARY TABLE test_users AS SELECT user_id FROM user_token WHERE token LIKE '${tag}%';
      CREATE TEMPORARY TABLE test_classes AS SELECT activity_id FROM rail_activity WHERE project_id=${project};
      DELETE FROM ai_benefit_claim WHERE activity_id IN (SELECT activity_id FROM test_classes);
      DELETE FROM rail_activity WHERE project_id=${project};
      DELETE FROM ai_benefit_activity WHERE id IN (SELECT activity_id FROM test_classes);
      DELETE FROM rail_person WHERE project_id=${project};
      DELETE FROM rail_section_role WHERE project_id=${project};
      DELETE FROM rail_project_member WHERE project_id=${project};
      DELETE FROM rail_section WHERE project_id=${project};
      DELETE FROM rail_project WHERE id=${project};
      DELETE FROM user_token WHERE token LIKE '${tag}%';
      DELETE FROM user WHERE id IN (SELECT user_id FROM test_users);
      COMMIT;`)
  }
}
run().catch(e => { console.error(e);process.exitCode=1 })
