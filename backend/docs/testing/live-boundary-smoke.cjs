/* Real local frontend/backend/DB/Redis smoke with a loopback model stub, never a paid model. */
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const http = require('node:http');
const { execFileSync } = require('node:child_process');
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright');
assert.equal(process.env.LIVE_SMOKE_MODEL_STUB_CONFIRMED, '1',
  'Start the test backend with the documented local model overrides and explicitly confirm before running.');
const repo = path.resolve(__dirname, '../..');
const output = path.join(repo, 'target/learning-audit');
const java = 'D:\\Program Files\\Java\\jdk1.8.0_503\\bin\\java.exe';
const jdbc = 'C:\\Users\\unkrail\\.m2\\repository\\mysql\\mysql-connector-java\\8.0.27\\mysql-connector-java-8.0.27.jar';
const fixtureId = String(BigInt(Date.now()) * 1000n + BigInt(crypto.randomInt(1000)));
const tag = `regression_${crypto.randomBytes(16).toString('hex')}`;
const phone = `199${String(crypto.randomInt(100000000)).padStart(8, '0')}`;
const password = `Temporary-${crypto.randomBytes(16).toString('hex')}`;
const checks = [];
const requestNumbers = new Set();
let cookie, userId, tagged = false, browser, context, page, cleanup = false;
const modelRequests = [];
const modelServer = http.createServer(async (request, response) => {
  try {
    assert.equal(request.url, '/chat/completions');
    assert.equal(request.headers.authorization, 'Bearer local-regression-placeholder');
    let body = ''; for await (const chunk of request) body += chunk;
    modelRequests.push(JSON.parse(body));
    response.writeHead(200, { 'Content-Type': 'text/event-stream; charset=utf-8', 'Cache-Control': 'no-cache' });
    response.end(`data: ${JSON.stringify({ choices: [{ delta: { content: `LOCAL_AI_SMOKE_OK_${modelRequests.length}` } }] })}\n\ndata: [DONE]\n\n`);
  } catch { response.writeHead(500); response.end('local mock rejected request'); }
});
const ok = (data, label) => { assert.equal(data.code, 0, `${label}: ${data.msg}`); return data.data; };

async function api(endpoint, body) {
  const response = await fetch(`http://127.0.0.1:8080/palm/bank${endpoint}`, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...(cookie ? { Cookie: cookie } : {}) },
    body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(15000)
  });
  assert.equal(response.status, 200, endpoint);
  if (endpoint === '/user/register') cookie = response.headers.get('set-cookie')?.split(';')[0];
  return response.json();
}
function fixture(mode) {
  try {
    const result = execFileSync(java, ['-cp', `${path.join(output, 'fixture-classes')};${jdbc}`, 'LiveBoundaryFixture',
      mode, repo, String(userId), phone, tag, fixtureId, ...requestNumbers], { cwd: repo, encoding: 'utf8', windowsHide: true });
    assert.match(result, new RegExp(`FIXTURE_${mode.toUpperCase()}_OK=true`));
  } catch {
    throw new Error(`Fixture ${mode} failed; inspect ownership checks using local recovery metadata.`);
  }
}

async function main() {
  fs.mkdirSync(output, { recursive: true });
  await new Promise((resolve, reject) => { modelServer.once('error', reject); modelServer.listen(18081, '127.0.0.1', resolve); });
  const user = ok(await api('/user/register', { phone, password }), 'temporary registration');
  userId = user.id;
  assert.ok(Number.isInteger(userId) && cookie);
  ok(await api('/user/update/my-info', { nickname: tag, schoolName: '', email: '', gender: 0 }), 'tag account');
  tagged = true;
  // Recovery metadata contains no password, API key, Cookie or active transaction credential.
  fs.writeFileSync(path.join(output, 'live-boundary-fixture.json'), JSON.stringify({ userId, phone, tag, fixtureId }, null, 2));
  fixture('prepare');
  checks.push('temporary account registration/profile and isolated quota fixture');
  const before = ok(await api('/benefit/entitlements/me'), 'quota before');
  assert.equal(before.totalQuota, 5); assert.equal(before.usedQuota, 0);

  browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_CHROME_EXECUTABLE });
  context = await browser.newContext();
  const equals = cookie.indexOf('=');
  await context.addCookies([{ name: cookie.slice(0, equals), value: cookie.slice(equals + 1),
    url: 'http://127.0.0.1:5173', httpOnly: true, sameSite: 'Lax' }]);
  page = await context.newPage();
  const pageErrors = []; page.on('pageerror', error => pageErrors.push(error.message));
  await page.goto('http://127.0.0.1:5173/project', { waitUntil: 'domcontentloaded' });
  await page.getByRole('status').filter({ hasText: '已连接，可以发送问题' }).waitFor({ timeout: 30000 });
  const rejected = await page.evaluate(async () => {
    const payloads = [[], [null], [{ role: 'user', content: ' \t\n' }], [{ role: 'tool', content: 'x' }],
      Array.from({ length: 33 }, () => ({ role: 'user', content: 'x' })), [{ role: 'user', content: 'x'.repeat(8001) }],
      [...Array.from({ length: 4 }, () => ({ role: 'user', content: 'x'.repeat(8000) })), { role: 'user', content: 'x' }]];
    const results = [];
    for (const payload of payloads) {
      const response = await fetch('/palm/bank/ai/conversation/send-question', { method: 'POST', credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(payload) });
      results.push({ http: response.status, ...(await response.json()) });
    }
    return results;
  });
  for (const result of rejected) {
    assert.equal(result.http, 200); assert.equal(result.success, false); assert.equal(result.code, -1);
    assert.match(result.msg, /消息|角色|长度/);
  }
  const after = ok(await api('/benefit/entitlements/me'), 'quota after invalid requests');
  assert.equal(after.usedQuota, 0); assert.equal(after.remainingQuota, 5);
  assert.equal(modelRequests.length, 0, 'invalid payloads must never reach upstream');
  checks.push('7 invalid AI payloads rejected through real browser/proxy/SSE; real MySQL quota stays 5/0/5');

  await page.getByLabel('向 AI 提问').fill('本机回归测试');
  await page.getByRole('button', { name: '发送', exact: true }).click();
  await page.getByText('LOCAL_AI_SMOKE_OK_1', { exact: true }).waitFor({ timeout: 15000 });
  await page.getByRole('button', { name: '生成昨日对账说明', exact: true }).click();
  await page.getByText('LOCAL_AI_SMOKE_OK_2', { exact: true }).waitFor({ timeout: 15000 });
  assert.equal(modelRequests.length, 2);
  assert.equal(modelRequests[0].messages[0].role, 'user');
  assert.deepEqual(modelRequests[1].messages.map(message => message.role), ['system', 'user']);
  const afterValid = ok(await api('/benefit/entitlements/me'), 'quota after valid calls');
  assert.equal(afterValid.usedQuota, 2); assert.equal(afterValid.remainingQuota, 3);
  checks.push('real UI question and daily reconciliation stream local mock answers; each deducts exactly one quota');

  const tokens = await Promise.all(Array.from({ length: 32 }, async () => ok(await api('/trade/query/trading-token'), 'concurrent token')));
  assert.equal(new Set(tokens).size, 1); assert.equal(typeof tokens[0], 'string');
  requestNumbers.add(tokens[0]);
  const payment = { amount: '0.01', channelCode: 'WEI_CHAT_PAY', uniqueToken: tokens[0] };
  ok(await api('/user/recharge/do-recharge-amount', payment), 'simulated recharge');
  ok(await api('/user/recharge/do-recharge-amount', payment), 'same-request replay');
  assert.equal(String(ok(await api('/user/info/me'), 'balance').balance), '0.01');
  assert.notEqual((await api('/user/recharge/do-recharge-amount', { ...payment, amount: '0.02' })).code, 0);
  const secondToken = ok(await api('/trade/query/trading-token'), 'next token');
  assert.notEqual(secondToken, tokens[0]); requestNumbers.add(secondToken);
  ok(await api('/user/recharge/withdraw', { ...payment, uniqueToken: secondToken }), 'simulated withdrawal');
  assert.equal(Number(ok(await api('/user/info/me'), 'balance restored').balance), 0);
  assert.equal(ok(await api('/trade/my-trades'), 'temporary records').length, 2);
  checks.push('32 concurrent token requests agree; recharge replay no double credit; changed amount rejected; withdrawal restores zero');
  assert.deepEqual(pageErrors, []);
  await page.screenshot({ path: path.join(output, 'live-boundary-ai.png'), fullPage: true });
  checks.push('real frontend AI page establishes SSE without page errors');
}

(async () => {
  let failure;
  try { await main(); } catch (error) { failure = error; }
  finally {
    if (userId) { try { await api('/ai/conversation/un-connect', {}); } catch {} }
    if (browser) await browser.close();
    if (modelServer.listening) await new Promise(resolve => modelServer.close(resolve));
    if (tagged) {
      try { fixture('cleanup'); cleanup = true; }
      catch (error) { failure = failure || error; console.error('Temporary fixture cleanup requires attention; recovery metadata saved locally.'); }
    }
    const report = { checkedAt: new Date().toISOString(), passed: !failure, checks, fixtureRemoved: cleanup,
      externalModelCalled: false, localModelMockCalls: modelRequests.length, liveKafkaClaimTested: false };
    fs.writeFileSync(path.join(output, 'live-boundary-result.json'), JSON.stringify(report, null, 2));
    console.log(JSON.stringify(report));
    if (failure) { console.error(failure.message); process.exitCode = 1; }
  }
})();
