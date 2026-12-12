/* Real Chrome, isolated mock API. No business accounts, Redis, Kafka or AI provider calls. */
const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs')
const path = require('node:path')
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')
const dist = path.resolve(__dirname, '../dist')
const artifacts = path.resolve(__dirname, '../target/acceptance')
const people = { 7: { id: 7, nickname: '本人', logo: null }, 8: { id: 8, nickname: '作者甲', logo: null },
  9: { id: 9, nickname: '作者乙', logo: null }, 10: { id: 10, nickname: '共同用户', logo: null } }
const followed = new Set([8, 10])
let posts = Array.from({ length: 42 }, (_, index) => ({ id: String(9007199254740993n + BigInt(42 - index)),
  title: `同时间动态 ${index + 1}`, content: '滚动分页验收正文', author: people[8],
  createTime: '2026-10-01T08:00:00Z', zanCnt: 0, collectCnt: 0, viewCnt: 0 }))
posts.push({ ...posts[0], id: '9007199254740992', title: '乙的帖子', author: people[9] })
const cursors = new Map()
let cursorSequence = 0
let failNextFeed = false
let delayFeed = false
let feedRequests = 0
const mutations = []
const ok = data => ({ success: true, code: 0, msg: 'OK', data })
const paged = (rows, page, size = 10) => ({ result: rows.slice((page - 1) * size, page * size),
  totalSize: rows.length, pageSize: size, pageNumber: page })
const server = http.createServer(async (request, response) => {
  const url = new URL(request.url, 'http://localhost')
  const endpoint = url.pathname.replace(/^\/palm\/bank/, '')
  if (!url.pathname.startsWith('/palm/bank/')) {
    const file = url.pathname.startsWith('/assets/') ? path.join(dist, url.pathname) : path.join(dist, 'index.html')
    response.writeHead(200, { 'content-type': file.endsWith('.js') ? 'application/javascript' : file.endsWith('.css') ? 'text/css' : 'text/html' })
    response.end(fs.readFileSync(file)); return
  }
  try {
    let body = ''
    for await (const chunk of request) body += chunk
    const input = body ? JSON.parse(body) : undefined
    const page = Number(url.searchParams.get('pageNo') || 1)
    let result
    if (endpoint === '/user/info/me') result = ok(people[7])
    else if (endpoint === '/community/post/view-policy') result = ok(5000)
    else if (/^\/community\/post\/\d+\/effective-view$/.test(endpoint)) result = ok({ counted: false, viewCnt: 0, reason: 'ALREADY_COUNTED' })
    else if (endpoint === '/community/post/index-list') result = ok(paged(posts, page))
    else if (endpoint === '/community/post/hot-list') result = ok([])
    else if (endpoint === '/community/post/interaction-states') {
      assert.ok(input.length <= 50)
      result = ok(input.map(postId => ({ postId, liked: false, collectId: null, commentCount: 0 })))
    } else if (endpoint === '/community/follows/status') {
      result = ok(Object.fromEntries(input.map(id => [id, followed.has(id)])))
    } else if (/^\/community\/follows\/\d+$/.test(endpoint)) {
      const id = Number(endpoint.split('/').pop())
      mutations.push({ id, method: request.method })
      if (request.method === 'POST') followed.add(id)
      else if (request.method === 'DELETE') followed.delete(id)
      else throw new Error('Unexpected mutation verb')
      result = ok(request.method === 'POST')
    } else if (endpoint === '/community/follows') {
      const ids = url.searchParams.get('kind') === 'followers' ? [9] : [...followed]
      result = ok(paged(ids.map(id => ({ ...people[id], following: followed.has(id) })), page))
    } else if (/^\/community\/follows\/\d+\/common$/.test(endpoint)) result = ok(paged(followed.has(10) ? [people[10]] : [], page))
    else if (endpoint === '/community/feed/following') {
      feedRequests++
      const fingerprint = [...followed].sort().join(',')
      const token = url.searchParams.get('cursor')
      const state = token ? cursors.get(token) : { fingerprint, rows: posts.filter(p => followed.has(p.author.id)), offset: 0 }
      if (delayFeed) await new Promise(resolve => setTimeout(resolve, 300))
      if (failNextFeed) {
        failNextFeed = false; result = { success: false, code: 400, msg: '模拟信息流加载失败', data: null }
      } else if (!state || state.fingerprint !== fingerprint) result = { success: false, code: 400, msg: '关注关系已变化，请刷新关注动态', data: null }
      else {
        const rows = state.rows.slice(state.offset, state.offset + 10)
        const hasMore = state.offset + 10 < state.rows.length
        const nextCursor = hasMore ? `test-cursor-${++cursorSequence}` : null
        if (nextCursor) cursors.set(nextCursor, { ...state, offset: state.offset + 10 })
        result = ok({ result: rows, hasMore, nextCursor })
      }
    } else throw new Error(`Unexpected API: ${request.method} ${endpoint}`)
    response.writeHead(200, { 'content-type': 'application/json; charset=utf-8' }); response.end(JSON.stringify(result))
  } catch (error) { response.writeHead(500); response.end(error.message); console.error(error); process.exitCode = 1 }
})
async function main() {
  fs.mkdirSync(artifacts, { recursive: true })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  const base = `http://127.0.0.1:${server.address().port}`
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_CHROME_EXECUTABLE })
  try {
    const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
    const errors = []; page.on('pageerror', error => errors.push(error.message))
    await page.goto(`${base}/community`)
    await page.getByRole('button', { name: '我的关注', exact: true }).click()
    await page.getByRole('dialog').getByText('作者甲', { exact: true }).waitFor()
    await page.getByRole('dialog').getByRole('button', { name: '查看与 作者甲 的共同关注', exact: true }).click()
    await page.getByRole('dialog').getByText('共同用户', { exact: true }).waitFor()
    await page.getByRole('dialog').getByRole('button', { name: 'Close this dialog' }).click()
    await page.getByRole('button', { name: '我的粉丝', exact: true }).click()
    await page.getByRole('dialog').getByText('作者乙', { exact: true }).waitFor()
    await page.getByRole('dialog').getByRole('button', { name: '关注 作者乙', exact: true }).click()
    assert.ok(followed.has(9))
    await page.getByRole('dialog').getByRole('button', { name: 'Close this dialog' }).click()
    await page.getByText('关注动态', { exact: true }).click()
    await page.waitForFunction(() => document.querySelectorAll('.feed-item').length === 10)
    posts.unshift({ ...posts[0], id: '9007199254742999', title: '翻页期间的新动态' })
    failNextFeed = true
    await page.getByRole('button', { name: '加载更多', exact: true }).scrollIntoViewIfNeeded()
    await page.getByText('模拟信息流加载失败', { exact: true }).first().waitFor()
    const failedRequests = feedRequests
    await page.waitForTimeout(400)
    assert.equal(feedRequests, failedRequests, 'Failure must not cause an automatic retry loop')
    assert.equal(await page.locator('.feed-item').count(), 10, 'Existing rows must survive append failure')
    await page.locator('.feed-status').getByRole('button', { name: '重试', exact: true }).click()
    await page.waitForFunction(() => document.querySelectorAll('.feed-item').length >= 20)
    while (await page.getByRole('button', { name: '加载更多', exact: true }).count()) {
      await page.getByRole('button', { name: '加载更多', exact: true }).scrollIntoViewIfNeeded()
      await page.waitForTimeout(300)
    }
    const ids = await page.locator('.feed-item .feed-title').allTextContents()
    assert.equal(ids.length, 43); assert.equal(new Set(ids).size, ids.length)
    assert.ok(!ids.includes('翻页期间的新动态'))
    await page.getByRole('button', { name: '刷新列表', exact: true }).click()
    await page.getByText('翻页期间的新动态', { exact: true }).waitFor()
    await page.locator('.el-message').waitFor({ state: 'hidden' })
    await page.screenshot({ path: path.join(artifacts, 'following-feed.png'), fullPage: true })
    await page.getByRole('button', { name: '取消关注 作者甲', exact: true }).first().click()
    await page.waitForFunction(() => document.querySelectorAll('.feed-item').length === 1)
    assert.equal(await page.locator('.feed-title').textContent(), '乙的帖子')
    assert.ok(mutations.some(mutation => mutation.id === 8 && mutation.method === 'DELETE'))
    await page.setViewportSize({ width: 375, height: 812 })
    await page.evaluate(() => window.scrollTo(0, 0))
    await page.screenshot({ path: path.join(artifacts, 'following-feed-mobile.png'), fullPage: true })
    const overflow = await page.evaluate(() => ({ width: window.innerWidth, scroll: document.documentElement.scrollWidth,
      elements: [...document.querySelectorAll('header, main, section, input, .el-menu, .social-user')]
        .filter(el => el.getBoundingClientRect().right > window.innerWidth + 1)
        .map(el => ({ tag: el.tagName, class: el.className, right: el.getBoundingClientRect().right })) }))
    assert.ok(overflow.scroll <= overflow.width + 1, `No horizontal page overflow: ${JSON.stringify(overflow)}`)
    delayFeed = true
    await page.getByRole('button', { name: '刷新列表', exact: true }).click()
    await page.getByText('全部帖子', { exact: true }).click()
    await page.getByText('翻页期间的新动态', { exact: true }).waitFor()
    await page.waitForTimeout(500)
    assert.ok((await page.locator('.feed-item').count()) > 1, 'Late following response must not replace the all-posts list')
    assert.deepEqual(errors, [])
    console.log('SOCIAL_UI_PASS: follow/unfollow, common/followers, stable scroll/retry/new-post refresh, stale-response isolation, mobile layout.')
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 }).finally(() => { server.closeAllConnections(); server.close() })
