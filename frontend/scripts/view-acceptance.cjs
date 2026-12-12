/* Headless real Chrome + isolated mock API. Does not call any business service. */
const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs')
const path = require('node:path')
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')
const dist = path.resolve(__dirname, '../dist')
const artifacts = path.resolve(__dirname, '../target/acceptance')
const dwellMillis = 5000
const pastDwellMillis = dwellMillis + 200
const author = { id: 8, nickname: '浏览作者', logo: null }
const posts = Array.from({ length: 8 }, (_, i) => ({ id: String(9007199254740993n + BigInt(i)),
  title: `浏览帖子 ${i + 1}`, content: Array(18).fill(`正文 ${i + 1}`).join('\n'), author,
  zanCnt: 0, collectCnt: 0, viewCnt: 12 }))
posts[2].author = { id: 7, nickname: '本人', logo: null }
let user = 7
let failNext = false
let delayNext = false
const requests = []
const counted = new Set()
const ok = data => ({ success: true, code: 0, msg: 'OK', data })
const server = http.createServer(async (request, response) => {
  const url = new URL(request.url, 'http://localhost')
  const endpoint = url.pathname.replace(/^\/palm\/bank/, '')
  if (!url.pathname.startsWith('/palm/bank/')) {
    const file = url.pathname.startsWith('/assets/') ? path.join(dist, url.pathname) : path.join(dist, 'index.html')
    response.writeHead(200, { 'content-type': file.endsWith('.js') ? 'application/javascript' : file.endsWith('.css') ? 'text/css' : 'text/html' })
    response.end(fs.readFileSync(file)); return
  }
  try {
    let body = ''; for await (const chunk of request) body += chunk
    const input = body ? JSON.parse(body) : undefined
    let result
    if (endpoint === '/user/info/me') result = ok(user ? { id: user, nickname: '浏览读者' } : {})
    else if (endpoint === '/community/post/view-policy') result = ok(dwellMillis)
    else if (endpoint === '/community/post/index-list') result = ok({ result: posts, totalSize: posts.length, pageNumber: 1, pageSize: 10 })
    else if (endpoint === '/community/post/hot-list') result = ok([])
    else if (endpoint === '/community/follows/status') result = ok(Object.fromEntries(input.map(id => [id, false])))
    else if (endpoint === '/community/follows') result = ok({ result: [], totalSize: 0 })
    else if (endpoint === '/community/post/interaction-states') result = ok(input.map(postId => ({ postId, liked: false, collectId: null, commentCount: 0 })))
    else if (/^\/community\/post\/\d+\/effective-view$/.test(endpoint)) {
      assert.equal(request.method, 'POST')
      const id = endpoint.split('/')[3]; const viewer = user
      requests.push({ id, viewer })
      const post = posts.find(post => post.id === id); assert.ok(post)
      if (failNext) { failNext = false; response.writeHead(503); response.end('isolated failure'); return }
      if (delayNext) { delayNext = false; await new Promise(resolve => setTimeout(resolve, 1500)) }
      const key = `${viewer}:${id}`
      const add = !counted.has(key) && post.author.id !== viewer
      if (add) { counted.add(key); post.viewCnt++ }
      result = ok({ counted: add, viewCnt: post.viewCnt, reason: post.author.id === viewer ? 'SELF_VIEW' : add ? 'COUNTED' : 'ALREADY_COUNTED' })
    } else throw new Error(`Unexpected view test API ${request.method} ${endpoint}`)
    response.writeHead(200, { 'content-type': 'application/json; charset=utf-8' }); response.end(JSON.stringify(result))
  } catch (error) { response.writeHead(500); response.end(error.message); console.error(error); process.exitCode = 1 }
})
async function main() {
  fs.mkdirSync(artifacts, { recursive: true })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  const base = `http://127.0.0.1:${server.address().port}`
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_CHROME_EXECUTABLE })
  try {
    const page = await browser.newPage({ viewport: { width: 1280, height: 720 } })
    const errors = []; page.on('pageerror', error => errors.push(error.message))
    await page.addInitScript(() => Object.defineProperty(document, 'hidden', { configurable: true, get: () => true }))
    await page.goto(`${base}/community`)
    const card = index => page.locator('.feed-item').nth(index)
    await card(0).waitFor()
    const reveal = async () => page.evaluate(() => {
      Object.defineProperty(document, 'hidden', { configurable: true, get: () => false })
      document.dispatchEvent(new Event('visibilitychange'))
    })
    const hide = async () => page.evaluate(() => {
      Object.defineProperty(document, 'hidden', { configurable: true, get: () => true })
      document.dispatchEvent(new Event('visibilitychange'))
    })
    await card(0).locator('.view-probe').scrollIntoViewIfNeeded()
    await page.waitForTimeout(pastDwellMillis); assert.equal(requests.length, 0, 'Hidden document must not count')
    await reveal(); await page.waitForTimeout(4000)
    assert.equal(requests.length, 0, 'Four seconds must not satisfy the five-second dwell policy')
    await hide(); await page.waitForTimeout(1100)
    assert.equal(requests.length, 0, 'Hiding cancels a partially completed dwell')
    await reveal()
    await page.waitForTimeout(2000)
    assert.equal(requests.length, 0, 'Returning must restart the full dwell, not accumulate the previous four seconds')
    await page.waitForFunction(() => document.querySelector('.feed-item .browse-txt')?.textContent === '13')
    assert.equal(requests.filter(r => r.id === posts[0].id).length, 1)
    assert.ok(!requests.some(r => r.id === posts[7].id), 'Off-screen body must not report')
    await hide(); await card(1).locator('.view-probe').scrollIntoViewIfNeeded(); await reveal()
    await page.waitForTimeout(4000)
    await card(0).locator('.view-probe').scrollIntoViewIfNeeded()
    await page.waitForTimeout(pastDwellMillis)
    assert.ok(!requests.some(r => r.id === posts[1].id), 'Scrolling away after four seconds cancels the five-second dwell')
    assert.equal(requests.filter(r => r.id === posts[0].id).length, 1, 'Re-exposure is suppressed in this session')
    await hide(); await card(2).locator('.view-probe').scrollIntoViewIfNeeded(); await reveal()
    await page.waitForTimeout(pastDwellMillis)
    assert.ok(!requests.some(r => r.id === posts[2].id), 'Own post does not report')
    await hide(); await card(3).locator('.view-probe').scrollIntoViewIfNeeded(); failNext = true; await reveal()
    await page.getByText('浏览统计暂不可用，不影响阅读').waitFor()
    const failed = requests.filter(r => r.id === posts[3].id).length
    await page.waitForTimeout(pastDwellMillis)
    assert.equal(requests.filter(r => r.id === posts[3].id).length, failed, 'No failure retry loop')
    assert.equal(await card(3).locator('.browse-txt').textContent(), '12', 'Never increase speculatively on failure')
    assert.equal(await page.locator('.el-message').count(), 0, 'Passive failures do not toast')
    await page.setViewportSize({ width: 375, height: 812 })
    await page.locator('.view-notice').scrollIntoViewIfNeeded()
    await page.screenshot({ path: path.join(artifacts, 'view-statistics-unavailable-mobile.png') })
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1))
    await page.setViewportSize({ width: 1280, height: 720 })
    await page.getByRole('button', { name: '重新统计', exact: true }).click()
    await card(3).locator('.view-probe').scrollIntoViewIfNeeded()
    await page.waitForFunction(() => document.querySelectorAll('.feed-item .browse-txt')[3]?.textContent === '13')
    await hide(); await card(0).locator('.view-probe').scrollIntoViewIfNeeded()
    const beforeReload = requests.filter(r => r.id === posts[0].id).length
    await page.reload(); await card(0).waitFor(); await card(0).locator('.view-probe').scrollIntoViewIfNeeded(); await reveal()
    await page.waitForTimeout(pastDwellMillis)
    assert.equal(requests.filter(r => r.id === posts[0].id).length, beforeReload + 1, 'Reload actually reports after the full dwell')
    assert.equal(posts[0].viewCnt, 13, 'Reloaded duplicate acknowledgement does not inflate count')
    user = 9; await page.reload(); await card(0).waitFor(); await card(0).locator('.view-probe').scrollIntoViewIfNeeded(); await reveal()
    await page.waitForFunction(() => document.querySelector('.feed-item .browse-txt')?.textContent === '14')
    await hide(); await card(4).locator('.view-probe').scrollIntoViewIfNeeded(); delayNext = true; await reveal()
    await page.waitForTimeout(pastDwellMillis); const beforeNavigation = requests.length
    assert.equal(requests.filter(r => r.id === posts[4].id).length, 1, 'A delayed acknowledgement is pending before navigation')
    await page.evaluate(() => { history.pushState({}, '', '/login'); window.dispatchEvent(new PopStateEvent('popstate')) })
    await page.getByText('欢迎登录', { exact: true }).waitFor(); await page.waitForTimeout(1700)
    assert.equal(requests.length, beforeNavigation, 'Unmount cancels timers and late responses do not create new requests')
    user = 0; await page.goto(`${base}/community`); await card(0).waitFor(); await reveal()
    const anonymousBefore = requests.length; await page.waitForTimeout(pastDwellMillis)
    assert.equal(requests.length, anonymousBefore, 'Anonymous read does not report')
    await page.setViewportSize({ width: 375, height: 812 })
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1))
    assert.deepEqual(errors, [])
    console.log('VIEW_UI_PASS: 5000ms dwell/four-second rejection/full restart after hiding/offscreen/scroll cancellation/self, ack-only count, retry/no-toast, reload duplicate, another user, unmount, anonymous, 375px.')
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 }).finally(() => { server.closeAllConnections(); server.close() })
