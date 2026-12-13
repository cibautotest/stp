<template>
  <div ref="chartRef" class="chart-container" :style="{ height: height + 'px' }"></div>
</template>

<script setup lang="ts">
import { ref, onMounted, onUnmounted, watch } from 'vue'
import * as echarts from 'echarts'
import { alphaColor, chartColors } from '@/utils/designTokens'

interface DailyData {
  date: string
  success: number
  failed: number
}

const props = withDefaults(
  defineProps<{
    data: DailyData[]
    height?: number
  }>(),
  {
    height: 300
  }
)

const chartRef = ref<HTMLElement>()
let chart: echarts.ECharts | null = null

const initChart = () => {
  if (!chartRef.value) return

  chart = echarts.init(chartRef.value)

  // canvas 不认 var()：从 :root 读出品牌状态色，与页面标签同一组
  const success = chartColors.success()
  const danger = chartColors.danger()

  const option: echarts.EChartsOption = {
    tooltip: {
      trigger: 'axis',
      axisPointer: {
        type: 'line'
      }
    },
    legend: {
      data: ['成功', '失败'],
      bottom: 0
    },
    grid: {
      left: '3%',
      right: '4%',
      bottom: '12%',
      top: '3%',
      containLabel: true
    },
    xAxis: {
      type: 'category',
      boundaryGap: false,
      data: props.data.map((d) => d.date)
    },
    yAxis: {
      type: 'value',
      name: '用例数'
    },
    series: [
      {
        name: '成功',
        type: 'line',
        smooth: true,
        data: props.data.map((d) => d.success),
        itemStyle: {
          color: success
        },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: alphaColor(success, 0.3) },
            { offset: 1, color: alphaColor(success, 0.05) }
          ])
        }
      },
      {
        name: '失败',
        type: 'line',
        smooth: true,
        data: props.data.map((d) => d.failed),
        itemStyle: {
          color: danger
        },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: alphaColor(danger, 0.3) },
            { offset: 1, color: alphaColor(danger, 0.05) }
          ])
        }
      }
    ]
  }

  chart.setOption(option)
}

const resizeChart = () => {
  chart?.resize()
}

watch(
  () => props.data,
  () => {
    initChart()
  },
  { deep: true }
)

onMounted(() => {
  initChart()
  window.addEventListener('resize', resizeChart)
})

onUnmounted(() => {
  window.removeEventListener('resize', resizeChart)
  chart?.dispose()
})
</script>

<style scoped>
.chart-container {
  width: 100%;
}
</style>
