<template><div class="data-pie-chart" ref="chartDomRef"></div></template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import * as echarts from 'echarts/core'
import { TooltipComponent, LegendComponent, TitleComponent } from 'echarts/components'
import { PieChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'

echarts.use([TooltipComponent, LegendComponent, TitleComponent, PieChart, CanvasRenderer])
const props = defineProps<{ chartData: { tradeChannelName: string; amount: string }[] }>()
const chartDomRef = ref<HTMLDivElement>()
let chart: echarts.ECharts | undefined
let resizeObserver: ResizeObserver | undefined
function renderChart() {
  if (!chart) return
  const data = props.chartData.map(item => ({ name: item.tradeChannelName, value: Number(item.amount), exactAmount: item.amount }))
    .filter(item => item.value > 0)
  chart.setOption({
    title: { text: data.length ? '' : '暂无收支数据', left: 'center', top: 'center', textStyle: { fontSize: 14 } },
    tooltip: { trigger: 'item', formatter: (params: any) => `${params.name}：${params.data.exactAmount} 元（${params.percent}%）` },
    legend: { bottom: 0 },
    series: [{ type: 'pie', radius: ['25%', '60%'], data,
      label: { formatter: (params: any) => `${params.name}\n${params.data.exactAmount} 元` } }]
  }, { notMerge: true })
}
watch(() => props.chartData, renderChart, { deep: true })
onMounted(() => {
  chart = echarts.init(chartDomRef.value!)
  resizeObserver = new ResizeObserver(() => chart?.resize())
  resizeObserver.observe(chartDomRef.value!)
  renderChart()
})
onUnmounted(() => { resizeObserver?.disconnect(); chart?.dispose() })
</script>

<style scoped>.data-pie-chart { width: 100%; height: 300px; }</style>
