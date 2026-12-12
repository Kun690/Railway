<template><div class="data-bar-chart" ref="chartDomRef"></div></template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import * as echarts from 'echarts/core'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { BarChart } from 'echarts/charts'
import { CanvasRenderer } from 'echarts/renderers'

echarts.use([GridComponent, TooltipComponent, BarChart, CanvasRenderer])
const props = withDefaults(defineProps<{ chartData: { periodLabel: string; datePosition: number; amount: string }[]; unit?: string }>(), { unit: '元' })
const chartDomRef = ref<HTMLDivElement>()
let chart: echarts.ECharts | undefined
let resizeObserver: ResizeObserver | undefined
function renderChart() {
  chart?.setOption({
    grid: { left: 55, right: 20, bottom: 60, top: 40 },
    tooltip: { trigger: 'axis', valueFormatter: (value: unknown) => `${Number(value).toFixed(2)} ${props.unit}` },
    xAxis: { type: 'category', data: props.chartData.map(item => item.periodLabel || String(item.datePosition)),
      axisLabel: { rotate: 30, fontSize: 12 } },
    yAxis: { type: 'value', name: props.unit === '元' ? '金额（元）' : props.unit },
    color: [props.unit === '元' ? '#67c23a' : '#079b88'],
    series: [{ type: 'bar', barMaxWidth: 48, itemStyle: { borderRadius: [5,5,0,0] }, data: props.chartData.map(item => Number(item.amount)) }]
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

<style scoped>.data-bar-chart { width: 100%; height: 320px; }</style>
