/* Opt-in local E2E: real HTTP -> Redis -> WSL Kafka -> MySQL, no external AI. */
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync } = require('node:child_process');
assert.equal(process.env.LIVE_KAFKA_CLAIM_TEST_CONFIRMED, '1', 'Explicit local test confirmation required');

const repo = path.resolve(__dirname, '../..');
const java = 'D:\\Program Files\\Java\\jdk1.8.0_503\\bin\\java.exe';
const jdbc = 'C:\\Users\\unkrail\\.m2\\repository\\mysql\\mysql-connector-java\\8.0.27\\mysql-connector-java-8.0.27.jar';
const classes = path.join(repo, 'target/learning-audit/fixture-classes');
const topic = 'ai-entitlement-claim-v1', group = 'ai-entitlement-issuer';
const tag = `wsl_claim_${crypto.randomBytes(16).toString('hex')}`;
const activityId = Date.now() * 1000 + crypto.randomInt(1000); // Exact safe JS integer, unlike snowflake IDs.
assert.ok(Number.isSafeInteger(activityId));
const phone = `199${String(crypto.randomInt(100000000)).padStart(8, '0')}`;
const password = `Temporary-${crypto.randomBytes(16).toString('hex')}`;
const output = path.join(repo, 'target/learning-audit', tag);
fs.mkdirSync(output); // Unique directory; never overwrite another run's recovery metadata.
const checks = [];
let cookie, userId, eventId = '-', baseline, settled = false, retired = false, failure;
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
const save = (name, data) => fs.writeFileSync(path.join(output, name), JSON.stringify(data, null, 2));
const check = label => { checks.push(label); console.log(`PASS: ${label}`); };

function runJava(args, input) {
  try {
    return execFileSync(java, args, { cwd: repo, encoding: 'utf8', input, windowsHide: true,
      stdio: ['pipe', 'pipe', 'pipe'], timeout: 25000, maxBuffer: 1024 * 1024 }).trim();
  } catch { throw new Error('Local Java check failed; credentials and child stderr intentionally not printed.'); }
}
function fixture(mode) {
  return JSON.parse(runJava(['-cp', `${classes};${jdbc}`, 'LiveKafkaClaimFixture',
    mode, repo, String(userId), phone, tag, String(activityId), eventId]));
}
function kafka(mainClass, args, input) {
  return runJava(['-Dlog4j.configuration=file:D:/kafka/config/tools-log4j.properties',
    '-cp', 'D:\\kafka\\libs\\*', mainClass, '--bootstrap-server', 'localhost:9092', ...args], input);
}
function offsets(name) {
  const text = kafka('org.apache.kafka.tools.GetOffsetShell', ['--topic', name, '--time', '-1']);
  const values = {};
  for (const line of text.split(/\r?\n/)) {
    const match = line.match(/^([^:]+):(\d+):(\d+)$/);
    assert.ok(match && match[1] === name, 'Unexpected topic/offset output');
    values[match[2]] = Number(match[3]);
  }
  assert.equal(Object.keys(values).length, 3);
  return values;
}
async function waitCommitted(partition, expected) {
  const deadline = Date.now() + 25000;
  do {
    const text = kafka('org.apache.kafka.tools.consumer.group.ConsumerGroupCommand', ['--describe', '--group', group]);
    const rows = text.split(/\r?\n/).map(line => line.trim().split(/\s+/));
    const row = rows.find(fields => fields[0] === group && fields[1] === topic && fields[2] === String(partition));
    if (row && Number(row[3]) === expected && Number(row[4]) === expected && row[5] === '0') {
      return { partition: Number(partition), committedOffset: expected, endOffset: expected, lag: 0 };
    }
    await delay(500);
  } while (Date.now() < deadline);
  throw new Error('Business consumer did not commit the expected record');
}
async function api(endpoint, method = 'GET', body, authenticated = true) {
  const response = await fetch(`http://127.0.0.1:5173/palm/bank${endpoint}`, {
    method, headers: { Origin: 'http://127.0.0.1:5173',
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
      ...(authenticated && cookie ? { Cookie: cookie } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(15000)
  });
  assert.equal(response.status, 200, `HTTP status for ${endpoint}`);
  if (endpoint === '/user/register') cookie = response.headers.get('set-cookie')?.split(';')[0];
  return response.json();
}
function ok(response) { assert.equal(response.success, true); assert.equal(response.code, 0); return response.data; }
function quota(summary) {
  assert.equal(summary.totalQuota, 3); assert.equal(summary.usedQuota, 0); assert.equal(summary.remainingQuota, 3);
  assert.equal(summary.entitlements.length, 1);
  assert.equal(summary.entitlements[0].sourceActivityId, activityId);
}

async function main() {
  const beforeOffsets = offsets(topic), beforeDlt = offsets(`${topic}.DLT`);
  userId = ok(await api('/user/register', 'POST', { phone, password })).id;
  assert.ok(Number.isInteger(userId) && cookie);
  // Locator only: never save a password, Cookie, DB credential or API key.
  save('fixture.json', { userId, phone, tag, activityId, eventId, createdAt: new Date().toISOString() });
  ok(await api('/user/update/my-info', 'POST', { nickname: tag, schoolName: '', email: '', gender: 0 }));
  baseline = fixture('snapshot');
  save('baseline.json', { ...baseline, beforeOffsets, beforeDlt });
  fixture('prepare');
  const warmupDeadline = Date.now() + 90000;
  while (!fixture('ready').ready) {
    assert.ok(Date.now() < warmupDeadline, 'Actual scheduled Redis warmup timed out');
    await delay(2000);
  }
  check('isolated activity inserted; actual backend scheduler warmed Redis');
  const before = ok(await api('/benefit/entitlements/me'));
  assert.equal(before.totalQuota, 0); assert.deepEqual(before.entitlements, []);
  assert.equal(ok(await api(`/benefit/claims/activity/${activityId}`)), null);
  assert.equal(ok(await api(`/benefit/activities/${activityId}`)).displayStock, 2);
  const unauthenticated = await api(`/benefit/activities/${activityId}/claim`, 'POST', undefined, false);
  assert.equal(unauthenticated.success, false);
  check('zero initial quota; anonymous claim rejected through real frontend proxy');

  const replies = await Promise.all(Array.from({ length: 8 }, () => api(`/benefit/activities/${activityId}/claim`, 'POST')));
  const accepted = replies.filter(reply => reply.code === 0);
  assert.equal(accepted.length, 1, 'Exactly one concurrent request must be accepted');
  for (const reply of replies.filter(reply => reply.code !== 0)) assert.equal(reply.code, 2106);
  const claim = ok(accepted[0]);
  assert.equal(claim.status, 'PROCESSING'); assert.equal(typeof claim.eventId, 'string');
  assert.match(claim.eventId, /^\d{1,19}$/); eventId = claim.eventId;
  save('fixture.json', { userId, phone, tag, activityId, eventId });
  const statusHistory = ['PROCESSING'];
  const deadline = Date.now() + 20000;
  while (true) {
    const result = ok(await api(`/benefit/claims/${eventId}`));
    statusHistory.push(result.status);
    if (result.status === 'SUCCESS') { assert.equal(result.quotaAmount, 3); break; }
    assert.equal(result.status, 'PROCESSING'); assert.ok(Date.now() < deadline, 'Issuance timed out');
    await delay(250);
  }
  quota(ok(await api('/benefit/entitlements/me')));
  assert.equal(ok(await api(`/benefit/claims/activity/${activityId}`)).eventId, eventId);
  assert.equal(ok(await api(`/benefit/activities/${activityId}`)).displayStock, 1);
  const afterOffsets = offsets(topic);
  const changed = Object.keys(afterOffsets).filter(partition => afterOffsets[partition] !== beforeOffsets[partition]);
  assert.equal(changed.length, 1); const partition = changed[0];
  assert.equal(afterOffsets[partition], beforeOffsets[partition] + 1);
  const firstCommit = await waitCommitted(partition, afterOffsets[partition]); settled = true;
  const dbFirst = fixture('verify');
  check('8 concurrent HTTP claims: 1 PROCESSING, 7 duplicate refusals; SUCCESS persisted and quota is 3/0/3');
  save('issuance.json', { eventId, activityId, statusHistory, firstCommit, database: dbFirst });

  const wire = kafka('org.apache.kafka.tools.consumer.ConsoleConsumer', ['--topic', topic,
    '--partition', partition, '--offset', String(beforeOffsets[partition]), '--max-messages', '1',
    '--timeout-ms', '10000', '--consumer-property', 'enable.auto.commit=false',
    '--property', 'print.key=true', '--property', 'key.separator=|']);
  assert.ok(wire.startsWith(`${userId}|`));
  const event = JSON.parse(wire.slice(wire.indexOf('|') + 1));
  assert.equal(event.eventId, eventId); assert.equal(event.userId, userId);
  assert.equal(event.activityId, activityId); assert.equal(event.quotaAmount, 3); assert.equal(event.schemaVersion, 1);
  settled = false;
  kafka('kafka.tools.ConsoleProducer', ['--topic', topic, '--sync', '--property', 'parse.key=true',
    '--property', 'key.separator=|', '--producer-property', 'acks=all', '--producer-property', 'max.block.ms=10000',
    '--producer-property', 'delivery.timeout.ms=15000', '--producer-property', 'request.timeout.ms=10000'], `${wire}\n`);
  const replayCommit = await waitCommitted(partition, afterOffsets[partition] + 1); settled = true;
  assert.deepEqual(fixture('verify'), dbFirst);
  quota(ok(await api('/benefit/entitlements/me')));
  assert.equal((await api(`/benefit/activities/${activityId}/claim`, 'POST')).code, 2106);
  assert.deepEqual(offsets(`${topic}.DLT`), beforeDlt);
  save('duplicate-delivery.json', { eventId, replayCommit, databaseUnchanged: true, dltUnchanged: true });
  check('exact Kafka event redelivered and committed; no second entitlement/stock deduction; DLT unchanged');
}

(async () => {
  try { await main(); } catch (error) { failure = error; }
  finally {
    if (settled) {
      try {
        retired = fixture('retire').fixtureRetired;
        const retiredState = fixture('verify-retired');
        assert.equal(retiredState.otherDataSha256, baseline.otherDataSha256, 'Existing demo data changed');
        assert.equal((await api('/user/info/me')).success, false, 'Retired credentials still accepted');
        save('retirement.json', retiredState);
        check('test account/activity retired, login tokens removed, entitlement expired; existing demo data digest unchanged');
      } catch (error) { failure = failure || error; }
    }
    const report = { checkedAt: new Date().toISOString(), passed: !failure, checks, userId, activityId,
      eventId, fixtureRetired: retired, successfulClaimKeptForReplayDedup: retired, externalModelCalled: false,
      liveKafkaClaimTested: true, frontendProxyUsed: true, realBrowserUiTested: false,
      failure: failure ? failure.message : null };
    save('result.json', report);
    console.log(JSON.stringify(report, null, 2)); console.log(`EVIDENCE_DIRECTORY=${output}`);
    if (failure) process.exitCode = 1;
  }
})();
