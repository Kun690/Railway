/* UI contract tests use an isolated mock API and never call the real model or business database.
 * Run after npm run build. Provide PLAYWRIGHT_MODULE only when Playwright is not installed locally.
 */
const assert = require('node:assert/strict')
const http = require('node:http')
const fs = require('node:fs')
const path = require('node:path')
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')

const dist = path.resolve(__dirname, '../dist')
const artifacts = path.resolve(__dirname, '../target/acceptance')
const author = { id: 8, nickname: '评论作者', logo: null }
let replies = Array.from({ length: 6 }, (_, index) => ({
  id: 20 + index, commentId: 10, replyUser: author, repliedUser: author,
  repliedId: null, isMyReply: false, content: `已有回复 ${index + 1}`, createTime: '2026-10-01T01:00:00Z'
}))
let replySequence = 100
let rejectReplyOnce = false
const replyRequests = []
let aiRequests = 0
const aiCalls = []
const streamMethods = []
let quotaRejected = false
let stream
let boardRequests = 0
const ok = data => ({ success: true, code: 0, msg: 'OK', data })
const pageResult = (result, total = result.length) => ({ result, totalSize: total, pageSize: 5, pageNumber: 1 })

const server = http.createServer(async (request, response) => {
  const url = new URL(request.url, 'http://localhost')
  const endpoint = url.pathname.replace(/^\/palm\/bank/, '')
  if (endpoint === '/ai/conversation/connect') {
    streamMethods.push(request.method)
    response.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache' })
    response.write(': connected\n\n')
    stream = response
    request.on('close', () => { if (stream === response) stream = undefined })
    return
  }
  if (url.pathname.startsWith('/palm/bank/')) {
    let body = ''
    for await (const chunk of request) body += chunk
    const input = body ? JSON.parse(body) : null
    let result = ok(true)
    if (endpoint === '/user/info/me') result = ok({ id: 7, nickname: '验收用户', balance: '0.00' })
    else if (endpoint === '/community/post/view-policy') result = ok(5000)
    else if (/^\/community\/post\/\d+\/effective-view$/.test(endpoint)) result = ok({ counted: false, viewCnt: 0, reason: 'ALREADY_COUNTED' })
    else if (endpoint === '/community/post/index-list') result = ok(pageResult([
      { id: '934178103448829952', title: '回复验收帖子', content: '验收正文', zanCnt: 0, collectCnt: 0, viewCnt: 0 }
    ]))
    else if (endpoint === '/community/post/hot-list') result = ok([])
    else if (endpoint === '/community/post/interaction-states') result = ok([
      { postId: '934178103448829952', liked: false, collectId: null, commentCount: 1 }
    ])
    else if (endpoint.startsWith('/community/post/comment-list/')) result = ok(pageResult([
      { id: 10, commentUser: author, isMyComment: false, commentContent: '原评论', createTime: '2026-10-01T01:00:00Z' }
    ]))
    else if (endpoint.startsWith('/community/post/reply-list/')) {
      const page = Number(url.searchParams.get('pageNo') || 1)
      result = ok(pageResult(replies.slice((page - 1) * 5, page * 5), replies.length))
    } else if (endpoint === '/community/comment-reply') {
      if (rejectReplyOnce) {
        rejectReplyOnce = false
        result = { success: false, code: 400, msg: '模拟回复失败', data: null }
      } else {
        replyRequests.push(input)
        replies.unshift({ id: replySequence++, commentId: input.commentId, replyUser: { id: 7, nickname: '验收用户' },
          repliedUser: author, repliedId: input.replyId || null, isMyReply: true, content: input.content,
          createTime: '2026-10-01T01:00:00Z' })
        result = ok(replies[0].id)
      }
    } else if (endpoint.startsWith('/community/delete-reply/')) {
      replies = replies.filter(reply => reply.id !== Number(endpoint.split('/').pop()))
    } else if (endpoint.startsWith('/ai/conversation/') && request.method === 'POST') {
      aiRequests++
      aiCalls.push({ endpoint, input })
      if (quotaRejected) result = { success: false, code: 2110, msg: 'AI 配额不足', data: null }
      else {
        // Send tokens before the POST response to detect the old empty-answer race.
        const content = endpoint.endsWith('daily-reconciliation') ? '昨日对账：总收入 3.30 元，总支出 0.40 元。' : '普通问答正常。'
        stream?.write(`data: ${JSON.stringify({ choices: [{ delta: { content } }] })}\n\n`)
        stream?.write('data: [DONE]\n\n')
      }
    } else if (['/trade/my-trades', '/trade/query/support-trade-channel', '/trade/search/trade-user'].includes(endpoint)) result = ok([])
    else if (endpoint === '/trade/trade-checking-data') {
      boardRequests++
      result = ok({ refreshedAt: '2026-10-01T01:23:45Z', totalIncome: '3.30', totalExpense: '0.40',
        revenueList: [{ amount: '3.30', tradeChannelName: '微信' }],
        payList: [{ amount: '0.40', tradeChannelName: '微信' }] })
    } else if (endpoint === '/trade/trade-data') {
      const days = ['2026-09-25', '2026-09-26', '2026-09-27', '2026-09-28', '2026-09-29', '2026-09-30', '2026-10-01']
      const row = label => ({ periodLabel: label, datePosition: Number(label.replaceAll('-', '')), amount: '0.00' })
      result = ok({ dateList: days.map(row), monthList: Array.from({ length: 7 }, (_, i) => row(`2026-${String(i + 4).padStart(2, '0')}`)),
        refreshedAt: '2026-10-01T01:23:45Z' })
    } else throw new Error(`Unexpected mock endpoint: ${request.method} ${endpoint}`)
    response.writeHead(200, { 'content-type': 'application/json; charset=utf-8' })
    response.end(JSON.stringify(result))
    return
  }
  const file = url.pathname.startsWith('/assets/') ? path.join(dist, url.pathname) : path.join(dist, 'index.html')
  response.writeHead(200, { 'content-type': file.endsWith('.js') ? 'application/javascript' : file.endsWith('.css') ? 'text/css' : 'text/html' })
  response.end(fs.readFileSync(file))
})

async function main() {
  fs.mkdirSync(artifacts, { recursive: true })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  const base = `http://127.0.0.1:${server.address().port}`
  const browser = await chromium.launch({ headless: true, executablePath: process.env.PLAYWRIGHT_CHROME_EXECUTABLE })
  try {
    const page = await browser.newPage({ viewport: { width: 1440, height: 1000 } })
    const errors = []
    const settleTransitions = () => page.evaluate(() => Promise.all(document.getAnimations().map(animation => animation.finished.catch(() => {}))))
    page.on('pageerror', error => errors.push(error.message))
    await page.goto(`${base}/project`)
    await page.getByText('已连接，可以发送问题或生成对账说明').waitFor()
    await page.getByRole('button', { name: '生成昨日对账说明' }).click()
    await page.getByText('昨日对账：总收入 3.30 元，总支出 0.40 元。', { exact: true }).waitFor()
    await page.getByLabel('向 AI 提问').fill('你好')
    await page.getByRole('button', { name: '发送', exact: true }).click()
    await page.getByText('普通问答正常。', { exact: true }).waitFor()
    quotaRejected = true
    await page.getByRole('button', { name: '生成昨日对账说明' }).click()
    await page.getByText('本次请求未受理：AI 配额不足', { exact: true }).waitFor()
    await page.screenshot({ path: path.join(artifacts, 'ai-reconciliation.png'), fullPage: true })
    assert.equal(aiRequests, 3)
    assert.ok(streamMethods.length > 0)
    assert.ok(streamMethods.every(method => method === 'GET'))
    assert.deepEqual(aiCalls, [
      { endpoint: '/ai/conversation/daily-reconciliation', input: null },
      { endpoint: '/ai/conversation/send-question', input: [{ content: '你好', role: 'user' }] },
      { endpoint: '/ai/conversation/daily-reconciliation', input: null }
    ])
    quotaRejected = false

    await page.goto(`${base}/community`)
    await page.getByRole('button', { name: '查看评论', exact: true }).click()
    await page.getByText('原评论', { exact: true }).waitFor()
    await page.getByRole('button', { name: '查看回复', exact: true }).click()
    await page.getByText('已有回复 1', { exact: true }).waitFor()
    assert.equal(await page.locator('.reply-item button').filter({ hasText: '删除' }).count(), 0)
    await page.locator('.reply-thread .btn-next').click()
    await page.getByText('已有回复 6', { exact: true }).waitFor()
    await page.getByRole('button', { name: '回复评论', exact: true }).click()
    rejectReplyOnce = true
    await page.getByLabel('回复 评论作者', { exact: true }).fill('失败时保留的草稿')
    await page.getByRole('button', { name: '发表回复', exact: true }).click()
    await page.getByText('模拟回复失败', { exact: true }).waitFor()
    assert.equal(await page.getByLabel('回复 评论作者', { exact: true }).inputValue(), '失败时保留的草稿')
    await page.getByLabel('回复 评论作者', { exact: true }).fill('新增回复')
    await page.getByRole('button', { name: '发表回复', exact: true }).click()
    await page.getByText('新增回复', { exact: true }).waitFor()
    assert.deepEqual(replyRequests[0], { commentId: 10, content: '新增回复', commentType: 'REPLY' })
    const nestedTarget = page.locator('.reply-item').filter({ hasText: '已有回复 1' })
    await nestedTarget.getByRole('button', { name: '回复', exact: true }).click()
    await page.getByLabel('回复 评论作者', { exact: true }).fill('回复已有回复')
    await page.getByRole('button', { name: '发表回复', exact: true }).click()
    await page.getByText('回复已有回复', { exact: true }).waitFor()
    assert.equal(replyRequests[1].replyId, 20)
    await page.locator('.reply-item').filter({ hasText: '新增回复' }).getByRole('button', { name: '删除', exact: true }).click()
    await page.getByText('回复已删除', { exact: true }).waitFor()
    assert.equal(replies.some(reply => reply.content === '新增回复'), false)
    await settleTransitions()
    await page.screenshot({ path: path.join(artifacts, 'comment-replies.png'), fullPage: true })

    await page.goto(`${base}/transfer`)
    await page.getByText('汇总截至：2026-10-01', { exact: false }).waitFor()
    await page.getByRole('button', { name: '刷新汇总', exact: true }).click()
    await page.getByRole('button', { name: '收支汇总', exact: true }).click()
    await page.getByText('总收入：3.30 元', { exact: true }).waitFor()
    await page.getByText('总支出：0.40 元', { exact: true }).waitFor()
    assert.equal(boardRequests, 2)
    await settleTransitions()
    await page.screenshot({ path: path.join(artifacts, 'trade-summary.png'), fullPage: true })
    await page.goto(`${base}/report`)
    await page.getByText('近 7 日收入（含今日）', { exact: true }).waitFor()
    await page.getByRole('tab', { name: '支出', exact: true }).click()
    await page.getByText('近 7 日支出（含今日）', { exact: true }).waitFor()
    await page.getByRole('button', { name: '刷新图表', exact: true }).click()
    await page.getByText('汇总截至：2026-10-01', { exact: false }).waitFor()
    await page.screenshot({ path: path.join(artifacts, 'period-report.png'), fullPage: true })
    assert.deepEqual(errors, [])
    console.log('UI_ACCEPTANCE_PASS: AI 对账/问答/配额拒绝、回复/嵌套回复/分页/删除权限、看板刷新/金额/报表，无页面异常。')
  } finally { await browser.close() }
}
main().catch(error => { console.error(error); process.exitCode = 1 }).finally(() => { stream?.end(); server.closeAllConnections(); server.close() })
