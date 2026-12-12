/* Regression for password bytes, session cleanup and asynchronous claim recovery.
 * Uses built dist + real Chrome + an isolated mock API, never a real account/model/database.
 * Run npm run build first. PLAYWRIGHT_MODULE / PLAYWRIGHT_CHROME_EXECUTABLE are optional.
 */
const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs')
const path = require('node:path')
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')
const dist = path.resolve(__dirname, '../dist')
const ok = data => ({ success: true, code: 0, msg: 'OK', data })
const fail = (code, msg) => ({ success: false, code, msg, data: null })
const userA = { id: 7, nickname: '边界测试甲', balance: '1.00' }
const userB = { id: 8, nickname: '边界测试乙', balance: '0.00' }
const pending = id => ({ eventId: `test-event-${id}`, activityId: id, quotaAmount: 100, status: 'PROCESSING', failReason: null })
let state
function reset() {
  state = { loggedIn: true, user: userA, loginUser: userA, claims: {}, posts: 0,
    registerPosts: 0, passwordPosts: 0, loginPosts: 0, statusGets: 0, eventGets: 0,
    statusFailure: false, holdActivity: false, holdEvent: false, holdClaim: false,
    holdMe: false, holdLogin: false, holdProfile: false, holdBalance: false,
    meFailure: false, meHttpStatus: 200, held: [] }
}
reset()
const server = http.createServer(async (request, response) => {
  const url = new URL(request.url, 'http://localhost')
  if (!url.pathname.startsWith('/palm/bank/')) {
    const file = url.pathname.startsWith('/assets/') ? path.join(dist, url.pathname) : path.join(dist, 'index.html')
    response.writeHead(200, { 'content-type': file.endsWith('.js') ? 'application/javascript' : file.endsWith('.css') ? 'text/css' : file.endsWith('.svg') ? 'image/svg+xml' : 'text/html' })
    response.end(fs.readFileSync(file))
    return
  }
  const endpoint = url.pathname.slice('/palm/bank'.length)
  for await (const chunk of request) { /* consume request without logging credentials */ }
  const snapshot = state
  let result = ok(true)
  let status = 200
  let hold = false
  if (endpoint === '/user/info/me') {
    result = state.loggedIn && !state.meFailure ? ok(state.user) : fail(999, '未登录')
    status = state.meHttpStatus
    hold = state.holdMe
  } else if (endpoint === '/user/logout') { state.loggedIn = false }
  else if (endpoint === '/user/login') { state.loginPosts++; state.loggedIn = true; state.user = state.loginUser; result = ok(state.user); hold = state.holdLogin }
  else if (endpoint === '/user/register') { state.registerPosts++; state.loggedIn = true; result = ok(state.user) }
  else if (endpoint === '/user/update/password') { state.passwordPosts++ }
  else if (endpoint === '/user/update/my-info') { result = ok(state.user); hold = state.holdProfile }
  else if (endpoint === '/trade/query/trading-token') result = ok('test-trade-token')
  else if (['/user/recharge/do-recharge-amount', '/user/recharge/withdraw'].includes(endpoint)) {
    result = ok({ ...state.user, balance: '999.00' }); hold = state.holdBalance
  }
  else if (/^\/benefit\/activities\/\d+$/.test(endpoint)) {
    const id = Number(endpoint.split('/').pop())
    result = ok({ id, activityName: `边界测试活动 ${id}`, totalStock: 1000, displayStock: 1000,
      quotaAmount: 100, activityStatus: 'IN_PROGRESS', beginTime: '2026-10-01T00:00:00Z', endTime: '2026-11-01T00:00:00Z' })
  } else if (endpoint === '/benefit/entitlements/me') {
    const entitlements = Object.values(state.claims).filter(value => value.status === 'SUCCESS')
      .map(value => ({ sourceActivityId: value.activityId, totalQuota: 100, usedQuota: 0, remainingQuota: 100, status: 1, expireTime: null }))
    result = ok({ totalQuota: entitlements.length * 100, usedQuota: 0, remainingQuota: entitlements.length * 100, entitlements })
  } else if (/^\/benefit\/claims\/activity\/\d+$/.test(endpoint)) {
    const id = Number(endpoint.split('/').pop())
    state.statusGets++
    result = state.statusFailure ? fail(500, '模拟状态查询失败') : ok(state.claims[id] || null)
    hold = state.holdActivity && id === 1
  } else if (/^\/benefit\/claims\/test-event-\d+$/.test(endpoint)) {
    const id = Number(endpoint.split('-').pop())
    state.eventGets++
    result = ok(state.claims[id])
    hold = state.holdEvent
  } else if (/^\/benefit\/activities\/\d+\/claim$/.test(endpoint)) {
    const id = Number(endpoint.split('/').at(-2))
    state.posts++
    result = state.claims[id] ? fail(2106, '您已领取过该活动权益') : ok(pending(id))
    state.claims[id] = state.claims[id] || pending(id)
    hold = state.holdClaim
  } else if (endpoint === '/community/post/view-policy') result = ok(5000)
  else if (['/community/post/index-list', '/community/post/my-list', '/community/post/collect-list'].includes(endpoint)) {
    result = ok({ result: [], totalSize: 0, pageSize: 10, pageNumber: 1 })
  } else if (endpoint === '/community/post/hot-list') result = ok([])
  else if (endpoint === '/community/follow/statuses') result = ok({})
  else {
    response.writeHead(500, { 'content-type': 'application/json' })
    response.end(JSON.stringify(fail(500, `Unexpected mock endpoint: ${endpoint}`)))
    return
  }
  const send = () => {
    if (response.destroyed) return
    response.writeHead(status, { 'content-type': 'application/json; charset=utf-8' })
    response.end(JSON.stringify(result))
  }
  if (hold) snapshot.held.push(send)
  else send()
})

async function until(predicate, message) {
  for (let count = 0; count < 100; count++) {
    if (await predicate()) return
    await new Promise(resolve => setTimeout(resolve, 50))
  }
  throw Error(message)
}
function release() { state.held.splice(0).forEach(send => send()) }
async function requestUserInfo(page) {
  await page.evaluate(() => {
    const store = document.querySelector('#app').__vue_app__.config.globalProperties.$pinia._s.get('user')
    void store.getUserData()
  })
}
async function logout(page) {
  await page.locator('.header-account-dropdown').hover()
  await page.getByText('退出', { exact: true }).click()
  await page.waitForURL('**/login')
}
async function login(page) {
  await page.locator('.login-ipt input').nth(0).fill('13800138000')
  await page.locator('.login-ipt input').nth(1).fill('test-password')
  await page.locator('.login-btn').click()
  await page.waitForURL('**/account')
}

async function main() {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  const base = `http://127.0.0.1:${server.address().port}`
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_CHROME_EXECUTABLE })
  const errors = []
  async function open(route) {
    const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
    page.on('pageerror', error => errors.push(error.message))
    await page.goto(`${base}${route}`)
    await page.locator('.header-account-info .name').waitFor()
    return page
  }
  try {
    // Historical default avatar is adapted only for display; stored profile and custom avatar stay intact.
    const legacyAvatar = 'https://foruda.gitee.com/avatar/1715497260032278568/11772551_legacy_1715497259.png!avatar100'
    state.user = { ...userA, logo: legacyAvatar }
    let page = await open('/account')
    const avatars = page.locator('.el-avatar img')
    await until(async () => await avatars.count() === 2 && await avatars.evaluateAll(images =>
      images.every(image => image.src.startsWith('data:image/svg+xml') && image.complete && image.naturalWidth > 0)),
    'legacy/default avatar did not render from local SVG')
    const profileLogo = () => page.evaluate(() => document.querySelector('#app').__vue_app__.config.globalProperties.$pinia._s.get('user').userInfo.logo)
    assert.equal(await profileLogo(), legacyAvatar, 'display adaptation must not overwrite profile data')
    const customAvatar = 'data:image/svg+xml,' + encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="64" height="64"><rect width="64" height="64" fill="green"/></svg>')
    state.user = { ...userA, logo: customAvatar }
    await requestUserInfo(page)
    await until(async () => await avatars.evaluateAll((images, src) => images.every(image => image.getAttribute('src') === src), customAvatar),
      'custom avatar was replaced unexpectedly')
    assert.equal(await profileLogo(), customAvatar)
    assert.equal(await page.title(), 'AI 云账户系统 · lkl')
    const faviconHref = await page.locator('link[rel="icon"]').getAttribute('href')
    assert.match(faviconHref, /^\/assets\/default-avatar-[\w-]+\.svg$/)
    const faviconResponse = await page.request.get(`${base}${faviconHref}`)
    assert.equal(faviconResponse.status(), 200)
    assert.match(faviconResponse.headers()['content-type'], /image\/svg\+xml/)
    assert.match(await faviconResponse.text(), />lkl<\/text>/)
    await page.getByRole('menuitem', { name: 'AI 助手', exact: true }).waitFor()
    assert.equal(await page.getByRole('menuitem', { name: '项目平台', exact: true }).count(), 0)
    await page.close()
    console.log('BRANDING_UI_PASS: local avatar and favicon, AI assistant label; custom avatar and profile data preserved.')

    // Password rule applies only to new passwords; boundaries match Java UTF-8.
    reset(); page = await open('/register')
    const registerInputs = page.locator('.register-ipt input')
    await registerInputs.nth(0).fill('13800138000')
    await registerInputs.nth(1).fill('中'.repeat(24) + 'a')
    await registerInputs.nth(2).fill('中'.repeat(24) + 'a')
    await page.getByText('同意隐私协议', { exact: true }).click()
    await page.getByRole('button', { name: '注册提交' }).click()
    await page.getByText('密码的 UTF-8 编码不能超过72字节', { exact: true }).waitFor()
    assert.equal(state.registerPosts, 0)
    await registerInputs.nth(1).fill('中'.repeat(24))
    await registerInputs.nth(2).fill('中'.repeat(24))
    await page.getByRole('button', { name: '注册提交' }).click()
    await page.waitForURL('**/account')
    assert.equal(state.registerPosts, 1)
    await page.close()

    reset(); page = await open('/change-password')
    await page.locator('input[autocomplete="current-password"]').fill('test-old-password')
    const newInputs = page.locator('input[autocomplete="new-password"]')
    await newInputs.nth(0).fill('😀'.repeat(19))
    await newInputs.nth(1).fill('😀'.repeat(19))
    await page.getByRole('button', { name: '保存新密码' }).click()
    await page.getByText('密码的 UTF-8 编码不能超过72字节', { exact: true }).waitFor()
    assert.equal(state.passwordPosts, 0)
    await newInputs.nth(0).fill('😀'.repeat(18))
    await newInputs.nth(1).fill('😀'.repeat(18))
    await page.getByRole('button', { name: '保存新密码' }).click()
    await page.waitForURL('**/account')
    assert.equal(state.passwordPosts, 1)
    await page.close()

    reset(); page = await open('/login')
    await page.locator('.login-ipt input').nth(0).fill('13800138000')
    await page.locator('.login-ipt input').nth(1).fill('中'.repeat(24) + 'a')
    await page.locator('.login-btn').click()
    await page.waitForURL('**/account')
    assert.equal(state.loginPosts, 1)
    await page.close()

    // Logout + a late successful profile response must not resurrect the old identity.
    reset(); page = await open('/account')
    state.holdMe = true
    await requestUserInfo(page)
    await until(() => state.held.length === 1, 'profile request was not held')
    await logout(page)
    release()
    await until(async () => await page.locator('.header-account-info .name').count() === 0, 'logout left old identity')
    assert.equal(await page.locator('.ai-bank-header-menu').count(), 0)
    await page.waitForTimeout(200)
    assert.equal(await page.locator('.header-account-info .name').count(), 0)
    await page.close()

    // Current authentication expiry clears state (business 999 and HTTP 401).
    for (const httpStatus of [200, 401]) {
      reset(); page = await open('/account')
      state.loggedIn = false; state.meHttpStatus = httpStatus
      await requestUserInfo(page)
      await page.waitForURL('**/login')
      assert.equal(await page.locator('.header-account-info .name').count(), 0)
      assert.equal(await page.locator('.ai-bank-header-menu').count(), 0)
      await page.close()
    }

    // An old session's late 999 must not expire a newly logged-in user.
    reset(); page = await open('/account')
    state.holdMe = true; state.meFailure = true
    await requestUserInfo(page)
    await until(() => state.held.length === 1, 'expiry request was not held')
    await logout(page)
    state.holdMe = false; state.meFailure = false; state.loginUser = userB
    await login(page)
    release()
    await page.waitForTimeout(200)
    assert.equal(new URL(page.url()).pathname, '/account')
    assert.equal(await page.locator('.header-account-info .name').textContent(), userB.nickname)
    await page.close()

    // A late anonymous initialization error must not interrupt an in-flight login.
    reset(); state.loggedIn = false; state.holdMe = true; state.holdLogin = true
    page = await browser.newPage()
    page.on('pageerror', error => errors.push(error.message))
    await page.goto(`${base}/login`)
    await until(() => state.held.length === 1, 'initial anonymous lookup was not held')
    await page.locator('.login-ipt input').nth(0).fill('13800138000')
    await page.locator('.login-ipt input').nth(1).fill('test-password')
    await page.locator('.login-btn').click()
    await until(() => state.held.length === 2, 'login response was not held')
    state.held.shift()()
    await page.waitForTimeout(100)
    release()
    await page.waitForURL('**/account')
    assert.equal(await page.locator('.header-account-info .name').textContent(), userA.nickname)
    await page.close()

    // Late profile save / balance results must not restore A's identity or overwrite B.
    reset(); page = await open('/account'); state.holdProfile = true
    await page.getByRole('button', { name: '编辑', exact: true }).click()
    await page.getByRole('button', { name: '保存', exact: true }).click()
    await until(() => state.held.length === 1, 'profile save was not held')
    await logout(page)
    release()
    await page.waitForTimeout(200)
    assert.equal(await page.locator('.header-account-info .name').count(), 0)
    await page.close()

    for (const operation of ['模拟微信充值', '模拟微信提现']) {
      reset(); page = await open('/recharge'); state.holdBalance = true
      await page.locator('.recharge-ipt input').fill('0.10')
      await page.getByRole('button', { name: operation, exact: true }).click()
      await until(() => state.held.length === 1, 'balance response was not held')
      await logout(page)
      state.loginUser = userB
      await login(page)
      release()
      await page.waitForTimeout(200)
      const identity = await page.evaluate(() => {
        const user = document.querySelector('#app').__vue_app__.config.globalProperties.$pinia._s.get('user').userInfo
        return { id: user.id, balance: user.balance }
      })
      assert.deepEqual(identity, { id: 8, balance: '0.00' })
      await page.close()
    }

    // Dependent social state is also cleared by the real identity change.
    reset(); page = await open('/community')
    await page.evaluate(() => {
      document.querySelector('#app').__vue_app__.config.globalProperties.$pinia._s.get('social').following[8] = true
    })
    await logout(page)
    assert.deepEqual(await page.evaluate(() => {
      return { ...document.querySelector('#app').__vue_app__.config.globalProperties.$pinia._s.get('social').following }
    }), {})
    await page.close()

    // Unclaimed is a normal empty state: no error toast, claim is enabled.
    reset(); page = await open('/benefit')
    let claimButton = page.getByRole('button', { name: '领取权益', exact: true })
    await until(() => claimButton.isEnabled(), 'unclaimed activity stayed disabled')
    assert.equal(await page.locator('.el-message--error').count(), 0)
    await claimButton.click()
    await page.getByRole('button', { name: '发放中', exact: true }).waitFor()
    await page.reload()
    await page.getByRole('button', { name: '发放中', exact: true }).waitFor()
    assert.equal(await page.getByRole('button', { name: '发放中', exact: true }).isDisabled(), true)
    assert.equal(state.posts, 1)
    assert.ok(state.statusGets > 0)
    await page.close()

    // Restore terminal status and quota; a failed claim displays its reason.
    for (const status of ['SUCCESS', 'FAILED']) {
      reset(); state.claims[1] = { ...pending(1), status, failReason: status === 'FAILED' ? '模拟发放失败' : null }
      page = await open('/benefit')
      await page.locator('.claim-card').waitFor()
      if (status === 'SUCCESS') {
        await page.getByRole('button', { name: '已领取', exact: true }).waitFor()
        await until(async () => (await page.locator('.quota-number').textContent()) === '100', 'success quota was not restored')
      } else {
        await page.getByText('模拟发放失败', { exact: true }).waitFor()
        assert.equal(state.posts, 0)
      }
      await page.close()
    }

    // Failed lookup does not assert eligibility; explicit retry restores progress.
    reset(); state.statusFailure = true; state.claims[1] = pending(1)
    page = await open('/benefit')
    await page.getByRole('button', { name: '重试查询状态' }).waitFor()
    assert.equal(await page.getByRole('button', { name: '待确认领取状态' }).isDisabled(), true)
    state.statusFailure = false
    await page.getByRole('button', { name: '重试查询状态' }).click()
    await page.getByRole('button', { name: '发放中', exact: true }).waitFor()
    assert.equal(state.posts, 0)
    await page.close()

    // Switching activities rejects an old status response, including pending state.
    reset(); state.claims[1] = pending(1); state.holdActivity = true
    page = await open('/benefit')
    await until(() => state.held.length > 0, 'activity lookup was not held')
    await page.getByLabel('活动 ID').fill('2')
    await page.getByRole('button', { name: '查询', exact: true }).click()
    await until(() => page.getByRole('button', { name: '领取权益', exact: true }).isEnabled(), 'activity 2 lookup did not finish')
    release()
    await page.waitForTimeout(200)
    assert.equal(await page.locator('.claim-card').count(), 0)
    await page.getByText('边界测试活动 2', { exact: true }).waitFor()
    await page.close()

    // A late claim acceptance cannot attach its result to another activity.
    reset(); state.holdClaim = true
    page = await open('/benefit')
    await until(() => page.getByRole('button', { name: '领取权益', exact: true }).isEnabled(), 'claim was not ready')
    await page.getByRole('button', { name: '领取权益', exact: true }).click()
    await until(() => state.held.length > 0, 'claim POST was not held')
    await page.getByLabel('活动 ID').fill('2')
    await page.getByRole('button', { name: '查询', exact: true }).click()
    await page.getByText('边界测试活动 2', { exact: true }).waitFor()
    release()
    await page.waitForTimeout(200)
    assert.equal(await page.locator('.claim-card').count(), 0)
    assert.equal(state.posts, 1)
    await page.close()

    // Old event poll success is discarded after a different activity is selected.
    reset(); state.claims[1] = pending(1); state.holdEvent = true
    page = await open('/benefit')
    await page.getByRole('button', { name: '发放中', exact: true }).waitFor()
    state.claims[1] = { ...pending(1), status: 'SUCCESS' }
    await until(() => state.held.length > 0, 'event poll was not held')
    await page.getByLabel('活动 ID').fill('2')
    await page.getByRole('button', { name: '查询', exact: true }).click()
    await until(() => page.getByRole('button', { name: '领取权益', exact: true }).isEnabled(), 'activity 2 status was not resolved')
    release()
    await page.waitForTimeout(200)
    assert.equal(await page.locator('.claim-card').count(), 0)
    await page.getByText('边界测试活动 2', { exact: true }).waitFor()
    await page.close()

    // Recovery and error feedback remain usable on a narrow screen.
    reset(); state.statusFailure = true
    page = await open('/benefit')
    await page.setViewportSize({ width: 375, height: 812 })
    await page.getByRole('button', { name: '重试查询状态' }).waitFor()
    // The horizontal menu responds to resize asynchronously; wait for its observable layout state.
    await until(() => page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth),
      'narrow layout did not settle after viewport resize')
    const narrowLayout = await page.evaluate(() => ({
      viewport: window.innerWidth,
      scrollWidth: document.documentElement.scrollWidth,
      overflow: Array.from(document.querySelectorAll('body *')).filter(element => {
        const rect = element.getBoundingClientRect()
        return rect.width > 0 && (rect.right > window.innerWidth + 1 || rect.left < -1)
      }).slice(0, 12).map(element => ({ tag: element.tagName, class: element.getAttribute('class'), width: element.getBoundingClientRect().width }))
    }))
    assert.equal(narrowLayout.scrollWidth > narrowLayout.viewport, false, JSON.stringify(narrowLayout))
    await page.close()

    // Bounded auto polling stops after 8 requests; manual refresh can resume.
    reset(); state.claims[1] = pending(1)
    page = await open('/benefit')
    await page.getByRole('button', { name: '发放中', exact: true }).waitFor()
    await page.waitForTimeout(9500)
    assert.equal(state.eventGets, 8)
    await page.waitForTimeout(1200)
    assert.equal(state.eventGets, 8)
    state.claims[1] = { ...pending(1), status: 'SUCCESS' }
    await page.getByRole('button', { name: '刷新状态' }).click()
    await page.getByRole('button', { name: '已领取', exact: true }).waitFor()
    await page.close()

    assert.deepEqual(errors, [])
    console.log('BOUNDARY_UI_PASS: UTF-8 new-password limits/legacy login, logout/expiry/late profile isolation, empty/pending/final claim recovery, retry/activity isolation and bounded polling.')
  } finally {
    release()
    await browser.close()
    server.closeAllConnections()
    await new Promise(resolve => server.close(resolve))
  }
}
main().catch(error => { console.error(error.stack); server.close(); process.exitCode = 1 })
