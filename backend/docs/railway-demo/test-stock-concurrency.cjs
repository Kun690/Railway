// Integration test for the local railway profile and its dedicated MySQL schema.
const assert = require('node:assert/strict')
const { randomInt } = require('node:crypto')
const { execFileSync, spawn } = require('node:child_process')
const { setTimeout: delay } = require('node:timers/promises')

const port = Number(process.env.RAIL_DB_PORT || 3306)
assert.ok(process.env.RAIL_DB_PASSWORD && Number.isInteger(port))
const mysqlArgs = ['--default-character-set=utf8mb4', '--host=127.0.0.1', '--port=' + port,
  '--user=' + (process.env.RAIL_DB_USERNAME || 'railway_app'), '--batch', '--skip-column-names', 'railway_demo']
const options = { encoding: 'utf8', env: { ...process.env, MYSQL_PWD: process.env.RAIL_DB_PASSWORD }, windowsHide: true }
const sql = s => execFileSync('mysql', mysqlArgs, { ...options, input: s }).trim()
const base = 'http://127.0.0.1:18086/palm/bank'
const project = randomInt(1000000, 100000000)
const a = project * 4, b = a + 1, wire = a + 2
const prefix = '/rail/projects/' + project
const testName = 'stock-it-' + project

async function api(path, cookie, body) {
  const response = await fetch(base + path, { method: body ? 'POST' : 'GET',
    headers: { 'Content-Type': 'application/json', Cookie: cookie }, body: body && JSON.stringify(body) })
  assert.equal(response.status, 200)
  return response.json()
}
async function login(phone) {
  const resp = await fetch(base + '/user/login', { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ phone, password: 'RailDemo2026!' }) })
  const result = await resp.json()
  assert.equal(result.code, 0, result.msg)
  const cookie = resp.headers.get('set-cookie').split(';')[0]
  assert.ok(cookie.startsWith('railway-demo-token='))
  return cookie
}
const ok = r => { assert.equal(r.code, 0, r.msg); return r.data }
const rejected = r => { assert.notEqual(r.code, 0, 'expected rejection'); return r.msg }
const getToken = async user => ok(await api(prefix + '/stock-token', user))
const submit = (user, cmd) => api(prefix + '/stock-movements', user, cmd)
function transfer(token, line, fromId = a, toId = b, quantity = '1.00') {
  return { token, documentLine: line, fromId, toId, kind: 'TRANSFER', source: 'HANDOVER', specId: 1, quantity }
}
const balances = () => sql('SELECT quantity FROM rail_stock WHERE id IN (' + a + ',' + b + ') ORDER BY id').split(/\s+/)
const count = () => Number(sql('SELECT COUNT(*) FROM rail_movement WHERE project_id=' + project))

function seed() {
  sql(`START TRANSACTION;
  INSERT INTO rail_project(id,name) VALUES (${project},'${testName}');
  INSERT INTO rail_section VALUES (${project},11,'A'),(${project},12,'B');
  INSERT INTO rail_project_member VALUES (${project},501,1,1),(${project},504,1,1),(${project},502,1,0);
  INSERT INTO rail_section_role VALUES (${project},11,501,'MATERIAL_CLERK',1),(${project},12,501,'MATERIAL_CLERK',1),
    (${project},11,504,'MATERIAL_CLERK',1),(${project},12,504,'MATERIAL_CLERK',1),(${project},11,502,'MEMBER',1);
  INSERT INTO rail_depot VALUES (${a},${project},11,'test A'),(${b},${project},12,'test B');
  INSERT INTO rail_depot_grant VALUES (${project},${a},501,1),(${project},${b},501,1),
    (${project},${a},504,1),(${project},${b},504,1),(${project},${a},502,0);
  INSERT INTO rail_stock VALUES (${a},${project},${a},1,0),(${b},${project},${b},1,0),(${wire},${project},${b},2,0);
  COMMIT;`)
}
function cleanup() {
  assert.equal(sql(`SELECT name FROM rail_project WHERE id=${project}`), testName)
  sql('START TRANSACTION; SELECT id FROM rail_project WHERE id=' + project + ' FOR UPDATE;\n' +
    ['rail_stock_day','rail_movement','rail_stock','rail_depot_grant','rail_depot','rail_section_role','rail_project_member','rail_section']
      .map(t => 'DELETE FROM ' + t + ' WHERE project_id=' + project + ';').join('\n') +
    'DELETE FROM rail_project WHERE id=' + project + '; COMMIT;')
}

async function run() {
  const first = await login('13900000501'), second = await login('13900000504')
  const reader = await login('13900000502'), outside = await login('13900000503')
  seed()
  try {
    assert.deepEqual(ok(await api(prefix + '/stocks', outside)), [])
    rejected(await api(prefix + '/stock-token', reader))
    assert.equal(ok(await api(prefix + '/stocks', reader)).length, 1)
    const tokens = await Promise.all(Array.from({ length: 32 }, () => getToken(first)))
    assert.equal(new Set(tokens).size, 1)
    const t = tokens[0]
    for (const quantity of ['0','-1','1.001','1e17']) rejected(await submit(first, transfer(t,'invalid',a,b,quantity)))
    for (const cmd of [transfer(t,'same',a,a),transfer(t,'spec',a,wire),transfer(t,'foreign',a,2101)]) {
      rejected(await submit(first, cmd))
    }
    sql(`UPDATE rail_project_member SET can_transfer=0 WHERE project_id=${project} AND user_id=501`)
    rejected(await submit(first,transfer(t,'no-project-grant')))
    sql(`UPDATE rail_project_member SET can_transfer=1 WHERE project_id=${project} AND user_id=501;
         UPDATE rail_depot_grant SET can_write=0 WHERE project_id=${project} AND depot_id=${b} AND user_id=501`)
    rejected(await submit(first,transfer(t,'no-target-grant')))
    sql(`UPDATE rail_depot_grant SET can_write=1 WHERE project_id=${project} AND depot_id=${b} AND user_id=501;
         UPDATE rail_section_role SET active=0 WHERE project_id=${project} AND section_id=11 AND user_id=501`)
    rejected(await submit(first,transfer(t,'no-source-role')))
    sql(`UPDATE rail_section_role SET active=1 WHERE project_id=${project} AND section_id=11 AND user_id=501`)
    assert.equal(count(),0)
    console.log('PASS 32 concurrent token requests, quantity, spec, project and two-sided grants')

    const receipt = (token, id, qty, line) => ({ ...transfer(token,line,null,id,qty), kind:'RECEIPT', source:'PURCHASE' })
    ok(await submit(first,receipt(t,a,'10.00','in-A')))
    ok(await submit(second,receipt(await getToken(second),b,'20.00','in-B')))
    const issue = (token,line) => ({ ...transfer(token,line,a,null,'8.00'),kind:'ISSUE',source:'SITE' })
    const claims = await Promise.all([first,second].map(async (u,i) => submit(u,issue(await getToken(u),'out-'+i))))
    assert.equal(claims.filter(r => r.code === 0).length,1)
    assert.deepEqual(balances(),['2.00','20.00'])
    ok(await submit(first,receipt(await getToken(first),a,'8.00','restore-A')))
    const forward = transfer(await getToken(first),'forward')
    const reverse = transfer(await getToken(second),'reverse',b,a)
    for (const result of await Promise.all([submit(first,forward),submit(second,reverse)])) ok(result)
    assert.deepEqual(balances(),['10.00','20.00'])
    const concurrent = transfer(await getToken(first),'same-request')
    for (const result of await Promise.all(Array.from({length:12},() => submit(first,concurrent)))) {
      assert.equal(ok(result).requestNo, concurrent.token)
    }
    assert.equal(count(),7)
    assert.deepEqual(balances(),['9.00','21.00'])
    rejected(await submit(first,{...concurrent,quantity:'2.00'}))
    rejected(await submit(first,{...concurrent,token:await getToken(first)}))
    assert.equal(count(),7)
    console.log('PASS concurrent issues, reverse transfers, identical-request race and document uniqueness')

    // Force the credit to exceed DECIMAL(18,2) after the debit, on dedicated fixture rows.
    sql(`UPDATE rail_stock SET quantity=9999999999999999.99 WHERE id=${b}`)
    const rollback = transfer(await getToken(first),'rollback')
    assert.match(rejected(await submit(first,rollback)),/库存上限/)
    assert.deepEqual(balances(),['9.00','9999999999999999.99'])
    assert.equal(count(),7)
    sql(`UPDATE rail_stock SET quantity=21.00 WHERE id=${b}`)
    ok(await submit(first,rollback))
    assert.deepEqual(balances(),['8.00','22.00'])
    console.log('PASS rollback restores debit, leaves no document, same token succeeds on retry')

    // Hold a DB row beyond the ten-second Redis lease. The second retry must still see one fact.
    const hold = spawn('mysql',[...mysqlArgs,'--unbuffered','-e',
      `START TRANSACTION; SELECT id FROM rail_stock WHERE id=${a} FOR UPDATE; SELECT SLEEP(14); COMMIT;`],options)
    const held = new Promise((resolve,reject) => { hold.stdout.once('data',resolve); hold.once('error',reject) })
    const ended = new Promise((resolve,reject) => hold.once('exit',code => code===0 ? resolve() : reject(Error('DB hold '+code))))
    await held
    const long = transfer(await getToken(first),'lease-expiry')
    const firstAttempt = submit(first,long)
    await delay(800)
    assert.match(rejected(await submit(second,transfer(await getToken(second),'busy'))), /繁忙/)
    await delay(8500)
    for (const r of await Promise.all([firstAttempt,submit(first,long)])) assert.equal(ok(r).requestNo,long.token)
    await ended
    assert.deepEqual(balances(),['7.00','23.00'])
    assert.equal(count(),9)
    console.log('PASS write beyond the Redis lease and overlapping retry commit once')

    ok(await api(prefix + '/stock-board/refresh',first,{}))
    ok(await api(prefix + '/stock-board/refresh',first,{}))
    const board = ok(await api(prefix+'/stock-board?spec=1',first))
    assert.equal(board.all.balance,'30.00')
    assert.equal(board.all.transfers,5)
    assert.equal(board.all.received,'38.00')
    assert.equal(board.all.issued,'8.00')
    rejected(await api(prefix+'/stock-board?spec=1',reader))
    rejected(await api(prefix+'/stock-board?spec=1&stock='+b,reader))
    assert.equal(ok(await api(prefix+'/stock-board?spec=1&stock='+a,reader)).all.balance,'7.00')
    assert.equal(ok(await api(prefix+'/stock-movements?stock='+b,reader)).totalSize,0)
    assert.equal(ok(await api(prefix+'/stock-movements?kind=ISSUE',first)).totalSize,1)
    assert.equal(ok(await api(prefix+'/stock-movements?start=2000-01-01&end=2000-01-01',first)).totalSize,0)
    assert.equal(ok(await api(prefix+'/stock-movements',outside)).totalSize,0)
    assert.equal(ok(await api(prefix+'/stock-movements/'+long.token,first)).documentLine,'lease-expiry')
    rejected(await api(prefix+'/stock-movements/'+long.token,outside))
    console.log('PASS repeated snapshot refresh, project and warehouse totals, filtered counts and scoped detail')

    const raceToken = await getToken(first)
    const race = await Promise.all([a,b].map(id => submit(first,receipt(raceToken,id,'1.00','by-token-'+id))))
    assert.equal(race.filter(r => r.code===0).length,1)
    const [t1,t2] = await Promise.all([getToken(first),getToken(second)])
    const documentRace = await Promise.all([submit(first,receipt(t1,a,'1.00','same-document')),
      submit(second,receipt(t2,b,'1.00','same-document'))])
    assert.equal(documentRace.filter(r => r.code===0).length,1)
    assert.equal(count(),11)
    assert.equal(sql(`SELECT SUM(quantity) FROM rail_stock WHERE project_id=${project} AND spec_id=1`),'32.00')
    console.log('PASS disjoint inventory rows racing one token or one document line roll back the losing write')
  } finally { cleanup() }
}
run().catch(e => { console.error(e); process.exitCode=1 })
