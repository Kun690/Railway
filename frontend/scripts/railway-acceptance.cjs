/* Runs against a local railway profile with the railway-01 demo roster.
 * Build first with npm run build-only -- --mode railway --outDir target/rail-dist.
 */
const assert = require('node:assert/strict')
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')

async function main() {
  const { preview } = await import('vite')
  const server = process.env.RAIL_PREVIEW_RUNNING === '1' ? null : await preview({
    mode: 'railway', build: { outDir: 'target/rail-dist' },
    preview: { host: '127.0.0.1', port: 5173, strictPort: true }
  })
  let browser
  try {
    browser = await chromium.launch({ executablePath: process.env.PLAYWRIGHT_CHROME_EXECUTABLE })
    const baseURL = 'http://127.0.0.1:5173'
    const clerk = await browser.newContext({ baseURL, viewport: { width: 1360, height: 980 } })
    const page = await clerk.newPage()
    const errors = []
    page.on('pageerror', e => errors.push(e.message))
    const api = '/palm/bank'
    const a = '/rail/projects/1/sections/11/people'
    const b = '/rail/projects/1/sections/12/people'
    const c = '/rail/projects/2/sections/21/people'
    const password = 'RailDemo2026!'

    async function get(context, path) {
      const response = await context.request.get(api + path)
      assert.equal(response.status(), 200)
      return response.json()
    }
    async function post(context, path, data) {
      const response = await context.request.post(api + path, { data })
      assert.equal(response.status(), 200)
      return response.json()
    }
    async function login(context, suffix) {
      assert.equal((await post(context, '/user/login', { phone: '13900000' + suffix, password })).code, 0)
    }
    async function denied(context, path) {
      const result = await get(context, path)
      assert.notEqual(result.code, 0)
      assert.equal(result.data, null)
    }

    assert.equal((await get(clerk, '/rail/scopes')).code, 999)
    const initialProfile = page.waitForResponse(response => response.url().endsWith('/user/info/me'))
    await page.goto('/register')
    await initialProfile
    await page.getByRole('button', { name: /注.*册/ }).waitFor()
    assert.equal(new URL(page.url()).pathname, '/register')
    await page.goto('/login')
    await page.locator('input').nth(0).fill('13900000501')
    await page.locator('input').nth(1).fill(password)
    const loginResponse = page.waitForResponse(response => response.url().endsWith('/user/login'))
    await page.getByRole('button', { name: '登 录' }).click()
    assert.equal((await loginResponse).status(), 200)
    await page.getByRole('heading', { name: 'A 标段人员 · 2 人' }).waitFor()
    assert.deepEqual((await get(clerk, '/rail/scopes')).data.map(s => s.sectionId), [11, 12])
    await page.getByRole('button', { name: '收起导航' }).click()
    await page.getByRole('button', { name: '展开导航' }).click()
    const filter = page.getByPlaceholder('搜索姓名或人员编号')
    for (const keyword of ['陈峰', 'A-L01']) {
      await filter.fill(keyword)
      await page.getByText('本页匹配 1 人').waitFor()
      assert.equal(await page.getByRole('cell', { name: '林舟' }).count(), 0)
      assert.equal(await page.getByRole('cell', { name: '陈峰' }).count(), 1)
    }
    await filter.clear()
    await page.getByRole('cell', { name: '林舟' }).getByRole('button').click()
    await page.getByRole('heading', { name: '林舟 · 人员档案' }).waitFor()
    const certificate = await clerk.request.get(await page.getByText('下载持证材料').getAttribute('href'))
    assert.match(await certificate.text(), /A-M01/)
    await require('node:fs/promises').mkdir('target/acceptance', { recursive: true })
    await page.locator('.el-message').first().waitFor({ state: 'hidden' })
    await page.screenshot({ path: 'target/acceptance/railway-roster.png', fullPage: true })
    await page.getByRole('button', { name: '关闭档案' }).click()
    await page.getByRole('heading', { name: '人员构成' }).waitFor()
    await page.getByRole('button', { name: '陈峰' }).click()
    await page.getByText('防护一班').waitFor()
    await page.getByLabel('工作范围').selectOption('1/12')
    await page.getByRole('button', { name: '宋宁' }).waitFor()
    assert.equal(await page.getByText('防护一班').count(), 0)
    assert.equal((await get(clerk, a + '?size=1&page=2')).data.result[0].id, 1002)
    assert.equal((await get(clerk, a + '?size=1&page=2')).data.totalSize, 2)
    await denied(clerk, c)
    await denied(clerk, b + '/1001')

    const mobile = await browser.newContext({
      baseURL, storageState: await clerk.storageState(), hasTouch: true, viewport: { width: 375, height: 812 }
    })
    const phonePage = await mobile.newPage()
    phonePage.on('pageerror', error => errors.push(error.message))
    await phonePage.goto('/rail')
    await phonePage.getByRole('heading', { name: '人员构成' }).waitFor()
    const nav = phonePage.getByRole('button', { name: '打开导航' })
    await nav.tap()
    await phonePage.keyboard.press('Escape')
    await nav.waitFor()
    await nav.tap()
    await phonePage.getByRole('menuitem', { name: '项目搜索' }).tap()
    await phonePage.getByRole('heading', { name: '项目搜索' }).waitFor()
    assert.equal(await nav.getAttribute('aria-expanded'), 'false')
    assert.ok(await phonePage.locator('.rail-content').evaluate(el => el.scrollWidth <= el.clientWidth + 1))
    await phonePage.getByRole('button', { name: '账户菜单' }).tap()
    await phonePage.getByText('退出', { exact: true }).waitFor()
    await mobile.close()
    console.log('PASS roster filter, profile close, desktop navigation, 375px drawer and account menu')

    const other = await browser.newContext({ baseURL })
    await login(other, '503')
    assert.deepEqual((await get(other, '/rail/scopes')).data.map(s => s.projectId), [2])
    assert.equal((await get(other, c)).data.totalSize, 1)
    for (const path of [a, a + '/1001?actor=501', c + '/1001', a + '/1001/credential']) await denied(other, path)
    for (const path of ['/trade/my-trades', '/search/keywords/search-all', '/community/post/index-list']) {
      assert.equal((await other.request.get(api + path)).status(), 404)
    }
    assert.equal((await other.request.post(api + '/user/recharge/withdraw', { data: {} })).status(), 404)

    const member = await browser.newContext({ baseURL })
    await login(member, '502')
    const own = (await get(member, b)).data
    assert.equal(own.totalSize, 1)
    assert.deepEqual(own.result.map(p => p.id), [1003])
    await denied(member, b + '/1004')
    await denied(member, a)
    console.log('PASS authenticated roster, pagination, role, section, project, credential and legacy-route isolation')

    // Hold a real East-project response until the West-project table has rendered.
    const manager = await browser.newContext({ baseURL })
    await login(manager, '504')
    const switched = await manager.newPage()
    switched.on('pageerror', e => errors.push(e.message))
    let held, release, finished
    const started = new Promise(resolve => { held = resolve })
    const gate = new Promise(resolve => { release = resolve })
    const delivered = new Promise(resolve => { finished = resolve })
    await switched.route('**' + a + '?*', async route => {
      const response = await route.fetch()
      held()
      await gate
      try { await route.fulfill({ response }) } finally { finished() }
    })
    await switched.goto('/rail')
    await Promise.race([started, switched.waitForTimeout(15000).then(() => { throw Error('East roster did not load') })])
    await switched.getByLabel('工作范围').selectOption('2/21')
    await switched.getByRole('button', { name: '许川' }).waitFor()
    release()
    await delivered
    await switched.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve))))
    assert.equal(await switched.getByRole('button', { name: '陈峰' }).count(), 0)
    assert.equal(await switched.getByRole('heading', { name: 'C 标段人员 · 1 人' }).count(), 1)
    console.log('PASS delayed East roster resolved after West roster')

    // Registration uses a fresh account with no grants. Only its own profile and password are edited.
    const fresh = await browser.newContext({ baseURL })
    const phone = '139' + require('crypto').randomInt(100000000).toString().padStart(8, '0')
    const firstPassword = '中'.repeat(24)
    const nextPassword = '施'.repeat(24)
    assert.notEqual((await post(fresh, '/user/register', { phone, password: firstPassword + 'a' })).code, 0)
    const registered = await post(fresh, '/user/register', { phone, password: firstPassword })
    assert.equal(registered.code, 0)
    assert.deepEqual((await get(fresh, '/rail/scopes')).data, [])
    await denied(fresh, a)
    const edited = await post(fresh, '/user/update/my-info', { id: 501, nickname: '名册回归', email: 'rail@example.test' })
    assert.equal(edited.data.id, registered.data.id)
    assert.equal((await get(fresh, '/user/info/me')).data.nickname, '名册回归')
    assert.equal((await get(clerk, '/user/info/me')).data.nickname, '林舟')
    assert.notEqual((await post(fresh, '/user/update/password', { currentPassword: firstPassword, newPassword: nextPassword + 'a' })).code, 0)
    const stale = await browser.newContext({ baseURL, storageState: await fresh.storageState() })
    assert.equal((await post(fresh, '/user/update/password', { currentPassword: firstPassword, newPassword: nextPassword })).code, 0)
    assert.equal((await get(stale, '/user/info/me')).code, 999)
    assert.equal((await get(fresh, '/user/info/me')).code, 0)
    assert.equal((await post(fresh, '/user/logout', {})).code, 0)
    assert.equal((await get(fresh, '/rail/scopes')).code, 999)
    assert.equal((await post(fresh, '/user/login', { phone, password: nextPassword })).code, 0)
    assert.deepEqual(errors, [])
    console.log('PASS registration, 72/73 UTF-8 bytes, own profile, password rotation, logout and re-login')
  } finally {
    if (browser) await browser.close()
    if (server) await new Promise(resolve => server.httpServer.close(resolve))
  }
}
main().catch(error => { console.error(error); process.exitCode = 1 })
