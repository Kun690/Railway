// Use the running local railway preview, seeded with railway-02-demo.sql.
const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const { chromium } = require(process.env.PLAYWRIGHT_MODULE || 'playwright')

async function main() {
  const browser = await chromium.launch({ executablePath: process.env.PLAYWRIGHT_CHROME_EXECUTABLE })
  try {
    const ctx = await browser.newContext({ baseURL: 'http://127.0.0.1:5173', viewport: { width: 1440, height: 1000 } })
    const api = '/palm/bank/rail/projects/1'
    const documentLine = 'DL-AB-001/1'
    const login = await ctx.request.post('/palm/bank/user/login', { data: { phone: '13900000501', password: 'RailDemo2026!' } })
    assert.equal((await login.json()).code, 0)
    async function read(path) {
      const result = await (await ctx.request.get(api + path)).json()
      assert.equal(result.code, 0, result.msg)
      return result.data
    }
    const ledger = await read('/stock-movements?kind=TRANSFER')
    const previous = ledger.result.find(row => row.documentLine === documentLine)
    const page = await ctx.newPage()
    const errors = []
    page.on('pageerror', e => errors.push(e.message))
    await page.goto('/rail')
    await page.getByRole('menuitem', { name: '物资台账' }).click()
    let command, committed
    if (!previous) {
      await page.getByRole('heading', { name: 'A 库结存 · 100.00 平方米' }).waitFor()
      assert.equal((await read('/stocks')).find(s => s.id === 1201).quantity, '20.00')
      await page.getByLabel('业务类型').selectOption('TRANSFER')
      await page.getByLabel('接收库位').selectOption('1201')
      await page.getByLabel('数量（平方米）').fill('12.50')
      await page.getByLabel('凭据行号').fill(documentLine)
      await page.route('**/stock-movements', async route => {
        command = route.request().postDataJSON()
        const response = await route.fetch()
        committed = await response.json()
        await route.abort('failed')
      }, { times: 1 })
      await page.getByRole('button', { name: '确认登记' }).click()
      await page.getByText('提交结果待确认，请用原单重试。').waitFor()
      assert.equal(committed.code, 0, committed.msg)
      assert.equal(committed.data.requestNo, command.token)
      console.log('PASS first POST committed; its response was discarded')
    } else {
      command = { token: previous.requestNo, kind: 'TRANSFER', fromId: 1101, toId: 1201, specId: 1,
        quantity: '12.50', documentLine, source: 'HANDOVER' }
      await page.evaluate(cmd => sessionStorage.setItem('rail-pending/501/1/1101', JSON.stringify(cmd)), command)
      console.log('Rechecking the committed demo request')
    }
    await page.reload()
    const retry = page.waitForRequest(r => r.method() === 'POST' && r.url().endsWith('/stock-movements'))
    await page.getByRole('button', { name: '重试原单' }).click()
    assert.deepEqual((await retry).postDataJSON(), command)
    await page.getByText('已登记 · ' + documentLine + ' · 流水号 ' + command.token).waitFor()
    await page.getByRole('heading', { name: 'A 库结存 · 87.50 平方米' }).waitFor()
    const stocks = await read('/stocks')
    assert.deepEqual(stocks.filter(s => s.specId === 1).map(s => s.quantity), ['87.50', '32.50'])
    const transfers = await read('/stock-movements?kind=TRANSFER')
    assert.equal(transfers.totalSize, 1)
    assert.equal(transfers.result[0].requestNo, command.token)
    const changed = await ctx.request.post(api + '/stock-movements', { data: { ...command, quantity: '13.00' } })
    assert.notEqual((await changed.json()).code, 0)

    await page.getByRole('tab', { name: '物资看板' }).click()
    await page.getByLabel('统计范围').selectOption('project')
    await page.getByText(/全期收入 0.00 · 发出 0.00 · 结存 120.00 平方米 · 调拨 1 笔/).waitFor()
    const board = await read('/stock-board?spec=1')
    assert.equal(board.days.length, 7)
    assert.equal(board.months.length, 7)
    assert.equal(board.all.balance, '120.00')
    assert.equal(board.all.transfers, 1)
    await page.setViewportSize({ width: 1440, height: 1280 })
    await page.locator('.data-bar-chart canvas').waitFor()
    await fs.mkdir('target/acceptance', { recursive: true })
    await page.screenshot({ path: 'target/acceptance/rail-stock-board.png', fullPage: true })
    await page.getByRole('tab', { name: '出入库流水' }).click()
    await page.getByLabel('项目流水号').fill(command.token)
    await page.getByRole('button', { name: '查单', exact: true }).click()
    await page.getByRole('status').filter({ hasText: 'A 库 · B 库' }).waitFor()
    await page.getByLabel('流水范围').selectOption('project')
    await page.getByRole('tabpanel', { name: '出入库流水' }).getByLabel(/^类型/).selectOption('TRANSFER')
    await page.getByText('共 1 笔').waitFor()

    const manager = await browser.newContext({ baseURL: 'http://127.0.0.1:5173' })
    const readLogin = await manager.request.post('/palm/bank/user/login', { data: { phone: '13900000504', password: 'RailDemo2026!' } })
    assert.equal((await readLogin.json()).code, 0)
    const readPage = await manager.newPage()
    await readPage.goto('/transfer')
    await readPage.getByRole('heading', { name: 'A 库结存 · 87.50 平方米' }).waitFor()
    assert.equal(await readPage.getByRole('button', {name:'确认登记'}).count(),0)
    console.log('PASS document lookup, scoped ledger filter and read-only stock page')
    assert.deepEqual(errors, [])
    console.log('PASS same Token and payload after reload; 1 transfer, A=87.50 B=32.50 project=120.00')
    console.log('PASS project board counts 1 transfer, external receipt/issue 0.00, seven days/months')
  } finally { await browser.close() }
}
main().catch(e => { console.error(e); process.exitCode = 1 })
