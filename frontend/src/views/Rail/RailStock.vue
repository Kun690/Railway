<template>
  <p v-if="error" role="alert">{{ error }}</p>
  <el-button v-if="error" @click="loadStocks">重查库存</el-button>
  <div v-if="local.length" class="rail-panel stock-summary">
    <label>库存对象
      <select v-model.number="selected" aria-label="库存对象">
        <option v-for="s in local" :key="s.id" :value="s.id">{{ s.depotName }} · {{ s.specName }}</option>
      </select>
    </label>
    <h2 v-if="item">{{ item.depotName }}结存 · <strong>{{ item.quantity }}</strong> {{ item.unit }}</h2>
  </div>
  <template v-if="item">
    <StockEntry :key="item.id" :project="scope.projectId" :stock="item" :stocks="stocks" @saved="afterSave" />
    <el-tabs v-model="tab" class="rail-panel stock-tabs">
      <el-tab-pane label="出入库流水" name="ledger">
        <form class="lookup" @submit.prevent="lookup">
          <label>项目流水号<input v-model.trim="requestNo" required placeholder="输入流水号查单" /></label>
          <el-button native-type="submit">查单</el-button>
        </form>
        <p v-if="lookupResult" role="status">{{ lookupResult }}</p>
        <div class="stock-filters">
          <label>流水范围<select v-model="ledgerLevel"><option value="stock">当前库存对象</option><option value="project">项目授权库位</option></select></label>
          <label>类型<select v-model="kind">
            <option value="">全部</option><option v-for="(label,k) in kinds" :key="k" :value="k">{{ label }}</option>
          </select></label>
          <label>起始日期<input v-model="start" type="date" /></label>
          <label>截止日期<input v-model="end" type="date" /></label>
        </div>
        <table class="movements">
          <thead>
            <tr>
              <th>业务时间</th><th>类型 / 来源</th><th>发出库 → 接收库</th>
              <th>数量 / 规格</th><th>经办人</th><th>凭据行号 / 流水号</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in rows" :key="row.requestNo">
              <td data-label="业务时间">{{ row.businessTime }}</td>
              <td data-label="类型 / 来源">
                <strong>{{ kinds[row.kind] }}</strong><small>{{ sources[row.source] }}</small>
              </td>
              <td data-label="发出库 → 接收库">{{ row.fromName || '—' }} → {{ row.toName || '—' }}</td>
              <td data-label="数量 / 规格">
                <strong>{{ row.quantity }} {{ row.unit }}</strong><small>{{ row.specName }}</small>
              </td>
              <td data-label="经办人">{{ row.actorName }}</td>
              <td data-label="凭据行号 / 流水号">{{ row.documentLine }}<small>{{ row.requestNo }}</small></td>
            </tr>
          </tbody>
        </table>
        <p v-if="!rows.length && !ledgerError" class="empty-ledger">当前条件下暂无流水</p>
        <el-pagination v-if="total > 20" v-model:current-page="page" :total="total" :page-size="20" layout="prev,pager,next"/>
        <p class="ledger-count">共 {{ total }} 笔</p>
      </el-tab-pane>
      <el-tab-pane label="物资看板" name="board">
        <div class="board-controls">
          <router-link :to="{path:'/project',query:{scope:scope.projectId+'/'+scope.sectionId}}">查看昨日台账与 AI 日报</router-link>
          <label>统计范围<select v-model="level"><option value="stock">当前库存对象</option><option value="project">项目同规格合计</option></select></label>
          <el-button @click="refreshBoard" :loading="refreshing">刷新快照</el-button>
        </div>
        <p v-if="boardError" role="alert">{{ boardError }}</p>
        <template v-if="board">
          <p class="snapshot">快照时间（北京时间） {{ board.refreshedAt }}</p>
          <p class="board-summary">全期收入 {{ board.all.received }} · 发出 {{ board.all.issued }} · 结存 {{ board.all.balance }} {{ board.unit }} · 调拨 {{ board.all.transfers }} 笔</p>
          <div class="board-controls">
            <label>期间<select v-model="period"><option value="days">近七日</option><option value="months">近七月</option></select></label>
            <label>指标<select v-model="metric"><option value="received">收入量</option><option value="issued">发出量</option><option value="balance">结存量</option></select></label>
          </div>
          <BarChart v-if="tab === 'board'" :chart-data="chart" :unit="board.unit" />
        </template>
      </el-tab-pane>
    </el-tabs>
    <p v-if="ledgerError" role="alert">{{ ledgerError }}</p>
  </template>
</template>
<script setup lang="ts">
import { computed, onUnmounted, ref, watch } from 'vue'
import { railGet, type RailScope } from '@/api/rail'
import { kinds, sources, postRail, type Stock, type Movement, type Board } from '@/api/stock'
import BarChart from '@/views/Report/Chart/BarChart.vue'
import StockEntry from './StockEntry.vue'

const props = defineProps<{ scope: RailScope }>()
const base = '/projects/' + props.scope.projectId
const life = new AbortController()
onUnmounted(() => life.abort())
const stocks = ref<Stock[]>([])
const selected = ref<number>()
const local = computed(() => stocks.value.filter(s => s.sectionId === props.scope.sectionId))
const item = computed(() => local.value.find(s => s.id === selected.value))
const error = ref('')
const ledgerError = ref('')
const boardError = ref('')
const tab = ref('ledger')
const kind = ref(''), start = ref(''), end = ref('')
const page = ref(1), total = ref(0), version = ref(0)
const rows = ref<Movement[]>([])
const ledgerLevel = ref('stock')
const requestNo = ref(''), lookupResult = ref('')
let lookupSeq = 0
async function lookup() {
  const seq = ++lookupSeq
  lookupResult.value = ''
  try {
    const row = await railGet<Movement>(base + '/stock-movements/' + encodeURIComponent(requestNo.value), life.signal)
    if (!life.signal.aborted && seq === lookupSeq) {
      lookupResult.value = [row.documentLine, kinds[row.kind], row.fromName, row.toName, row.specName,
        row.quantity + ' ' + row.unit, row.actorName, row.businessTime].filter(Boolean).join(' · ')
    }
  } catch (e) { if (!life.signal.aborted && seq === lookupSeq) lookupResult.value = reason(e) }
}
const board = ref<Board>()
const level = ref('stock'), period = ref<'days' | 'months'>('days')
const metric = ref<'received' | 'issued' | 'balance'>('balance')
const refreshing = ref(false)
const chart = computed(() => (board.value?.[period.value] || []).map(p => ({
  periodLabel: p.label, datePosition: Number(p.label.replaceAll('-', '')), amount: p[metric.value]
})))
const reason = (e: unknown) => e instanceof Error ? e.message : '读取失败'

async function loadStocks() {
  try {
    const result = await railGet<Stock[]>(base + '/stocks', life.signal)
    if (life.signal.aborted) return
    stocks.value = result
    if (!item.value) selected.value = local.value[0]?.id
    error.value = local.value.length ? '' : '此标段暂无获授权的库位。'
    version.value++
  } catch (e) { if (!life.signal.aborted) error.value = reason(e) }
}
void loadStocks()
watch([selected, kind, start, end, ledgerLevel], () => { page.value = 1 })
watch([selected, kind, start, end, ledgerLevel, page, version], async (_, __, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  rows.value = []
  total.value = 0
  ledgerError.value = ''
  if (!selected.value) return
  const q = new URLSearchParams({ page: String(page.value) })
  if (ledgerLevel.value === 'stock') q.set('stock', String(selected.value))
  if (kind.value) q.set('kind', kind.value)
  if (start.value) q.set('start', start.value)
  if (end.value) q.set('end', end.value)
  try {
    const result = await railGet<{ result: Movement[]; totalSize: number }>(base + '/stock-movements?' + q, controller.signal)
    if (!controller.signal.aborted) { rows.value = result.result; total.value = result.totalSize }
  } catch (e) { if (!controller.signal.aborted) ledgerError.value = reason(e) }
})
watch([selected, level, version, tab], async (_, __, cleanup) => {
  const controller = new AbortController()
  cleanup(() => controller.abort())
  board.value = undefined
  boardError.value = ''
  if (!item.value || tab.value !== 'board') return
  const filter = level.value === 'stock' ? '&stock=' + item.value.id : ''
  try {
    const data = await railGet<Board>(base + '/stock-board?spec=' + item.value.specId + filter, controller.signal)
    if (!controller.signal.aborted) board.value = data
  } catch (e) { if (!controller.signal.aborted) boardError.value = reason(e) }
})
async function refreshBoard() {
  refreshing.value = true
  try {
    const response = await postRail<boolean>(base + '/stock-board/refresh')
    if (response.code !== 0) throw new Error(response.msg)
    if (!life.signal.aborted) version.value++
  } catch (e) { if (!life.signal.aborted) boardError.value = reason(e) }
  finally { refreshing.value = false }
}
async function afterSave() {
  await loadStocks()
  if (!life.signal.aborted) await refreshBoard()
}
</script>
