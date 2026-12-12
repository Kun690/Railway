<template>
  <section class="trade-period-report" v-loading="loading">
    <div class="report-toolbar">
      <span>{{ refreshedAt ? `汇总截至：${refreshedAt}` : '尚未取得汇总数据' }}</span>
      <el-button :loading="loading" @click="refresh">刷新图表</el-button>
    </div>
    <p v-if="error" class="report-error" role="status">{{ error }}</p>
    <div class="report-charts">
      <div class="chart-box">
        <p>近 7 日{{ title }}（含今日）</p>
        <BarChart :chart-data="dateList" />
      </div>
      <div class="chart-box">
        <p>近 7 月{{ title }}（含本月）</p>
        <BarChart :chart-data="monthList" />
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import dayjs from 'dayjs'
import { Service } from '@/api/services/Service'
import BarChart from './Chart/BarChart.vue'

const props = defineProps<{ direction: 1 | 2; title: string }>()
const dateList = ref<any[]>([])
const monthList = ref<any[]>([])
const refreshedAt = ref('')
const loading = ref(false)
const error = ref('')
let disposed = false
onMounted(refresh)
onUnmounted(() => { disposed = true })

async function refresh() {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    const result = await Service.getTradeDataBoardUsingGet1(props.direction)
    if (disposed) return
    if (result.code !== 0) {
      error.value = result.msg || '汇总未成功，请重试。'
      return
    }
    dateList.value = result.data.dateList || []
    monthList.value = result.data.monthList || []
    refreshedAt.value = result.data.refreshedAt ? dayjs(result.data.refreshedAt).format('YYYY-MM-DD HH:mm:ss') : ''
  } catch {
    if (!disposed) error.value = '图表刷新失败，已保留上次成功的数据；请点击刷新重试。'
  } finally {
    if (!disposed) loading.value = false
  }
}
</script>

<style scoped>
.trade-period-report { height: 100%; color: var(--el-text-color-primary); }
.report-toolbar { display: flex; align-items: center; gap: 12px; margin-bottom: 16px; color: var(--el-text-color-secondary); }
.report-error { color: var(--el-color-danger); }
.report-charts { display: flex; gap: 16px; }
.chart-box { width: calc(50% - 8px); min-width: 0; }
@media (max-width: 760px) { .report-charts { flex-direction: column; } .chart-box { width: 100%; } }
</style>
