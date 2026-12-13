<template>
  <div class="home-view">
    <!-- AI 优化采纳率：衡量 AI 优化结果被原样保留的程度，放在首屏最上面 -->
    <section class="adopt-banner" aria-label="AI 优化采纳率">
      <div class="adopt-main">
        <div class="adopt-label">
          AI 优化采纳率
          <el-tooltip placement="bottom" :width="300" content="已应用的优化结果里，原样保留（未修改、未删除）的 AI 步骤占 AI 产出步骤的比例。统计近 30 天全部用户的优化。">
            <el-icon class="adopt-help"><Help /></el-icon>
          </el-tooltip>
        </div>
        <div class="adopt-value" :class="{ 'is-empty': adoption?.stepAdoptionRate == null }">{{ pct(adoption?.stepAdoptionRate) }}</div>
        <div class="adopt-sub">
          近 {{ adoption?.windowDays || 30 }} 天 · 优化 {{ adoption?.optimizeCount ?? 0 }} 次 · 应用 {{ adoption?.appliedCount ?? 0 }} 次<span v-if="adoption?.applyRate != null">（应用率 {{ pct(adoption.applyRate) }}）</span>
        </div>
      </div>
      <div class="adopt-metrics">
        <div class="adopt-metric"><span class="num">{{ adoption?.aiStepCount ?? 0 }}</span><span class="lbl">AI 产出步骤</span></div>
        <div class="adopt-metric"><span class="num">{{ adoption?.adoptedStepCount ?? 0 }}</span><span class="lbl">原样采纳步骤</span></div>
        <div class="adopt-metric"><span class="num">{{ todayOptimizeCount }}</span><span class="lbl">今日优化</span></div>
      </div>
      <div class="adopt-days">
        <div v-for="d in adoption?.daily ?? []" :key="d.date" class="adopt-day" :title="`${d.date} 采纳率 ${pct(d.stepAdoptionRate)} · 优化 ${d.optimizeCount} 次`">
          <div class="adopt-bar"><div class="adopt-fill" :class="{ 'is-none': d.stepAdoptionRate == null }" :style="{ height: d.stepAdoptionRate == null ? '4px' : `${d.stepAdoptionRate}%` }" /></div>
          <span class="adopt-day-label">{{ d.date.slice(5) }}</span>
        </div>
      </div>
    </section>

    <div class="stats-grid">
      <div class="stat-card">
        <div class="stat-icon projects"><el-icon><Folder /></el-icon></div>
        <div class="stat-info"><div class="stat-value">{{ stats.totalProjects }}</div><div class="stat-label">总项目数</div></div>
      </div>
      <div class="stat-card">
        <div class="stat-icon cases"><el-icon><Document /></el-icon></div>
        <div class="stat-info"><div class="stat-value">{{ stats.totalCases }}</div><div class="stat-label">总用例数</div></div>
      </div>
      <div class="stat-card">
        <div class="stat-icon success"><el-icon><CircleCheck /></el-icon></div>
        <div class="stat-info"><div class="stat-value">{{ stats.successCount }}</div><div class="stat-label">执行成功</div></div>
      </div>
      <div class="stat-card">
        <div class="stat-icon failed"><el-icon><CircleClose /></el-icon></div>
        <div class="stat-info"><div class="stat-value">{{ stats.failedCount }}</div><div class="stat-label">执行失败</div></div>
      </div>
    </div>

    <ScheduledTaskBoard />

    <div class="charts-grid">
      <div class="chart-card">
        <h3 class="chart-title">执行结果统计</h3>
        <BarChart :data="executionStats" :height="300" />
      </div>
      <div class="chart-card">
        <div class="chart-title-row">
          <h3 class="chart-title">近7日趋势</h3>
          <el-select v-model="trendProjectId" placeholder="全量项目" clearable size="small" class="chart-select" @change="currentPage = 1">
            <el-option label="全量项目" value="" />
            <el-option v-for="p in projectStore.projects" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
        </div>
        <LineChart :data="dailyStats" :height="300" />
      </div>
    </div>

    <div class="charts-grid is-wide-table">
      <div class="chart-card">
        <h3 class="chart-title">各项目近七日成功率</h3>
        <SuccessRateChart :data="projectRates" :height="300" />
      </div>
      <div class="chart-card">
        <div class="chart-title-row">
          <h3 class="chart-title">各项目详细数据</h3>
            <el-popover placement="bottom" :width="300" trigger="hover" :show-after="200">
              <template #reference>
                <el-icon class="help-icon" :size="16"><Help /></el-icon>
              </template>
              <div style="font-size:13px;line-height:1.8;">
                <p style="margin:0 0 8px;font-weight:600;">成功率颜色说明</p>
                <p style="margin:2px 0;"><el-tag type="success" size="small">绿色</el-tag>&nbsp; ≥ 设置的阈值，达标</p>
                <p style="margin:2px 0;"><el-tag type="danger" size="small">红色</el-tag>&nbsp; &lt; 设置的阈值，需关注</p>
                <p style="margin:2px 0;"><el-tag type="warning" size="small">黄色</el-tag>&nbsp; 未设置阈值</p>
                <p style="margin:8px 0 0;color:var(--color-text-secondary);font-size:12px;">前往【用例管理】→【设置告警】配置</p>
              </div>
            </el-popover>
          </div>
          <el-table :data="projectDetails" stripe class="project-table" height="300">
            <el-table-column prop="projectName" label="项目名称" min-width="110" />
            <el-table-column prop="total" label="用例数" width="75" align="center" />
            <el-table-column label="成功" width="55" align="center"><template #default="{ row }"><span class="success-count">{{ row.success }}</span></template></el-table-column>
            <el-table-column label="失败" width="55" align="center"><template #default="{ row }"><span class="failed-count">{{ row.failed }}</span></template></el-table-column>
            <el-table-column label="整体成功率" width="100" align="center">
              <template #default="{ row }"><el-tag :type="getRateTag(row.avgRate)" size="small">{{ row.avgRate.toFixed(1) }}%</el-tag></template>
            </el-table-column>
            <el-table-column label="7日平均成功率" width="122" align="center">
              <template #default="{ row }">
                <el-tag :type="getAlertTag(row.projectName, 'avg', row.weekAvgRate)" size="small">{{ row.weekAvgRate.toFixed(1) }}%</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="7日最低成功率" width="122" align="center">
              <template #default="{ row }">
                <el-tag :type="getAlertTag(row.projectName, 'min', row.weekMinRate)" size="small">{{ row.weekMinRate.toFixed(1) }}%</el-tag>
              </template>
            </el-table-column>
          </el-table>
        </div>
    </div>

    <div class="chart-card">
      <h3 class="chart-title">最近测试用例</h3>
      <el-table :data="recentCases" stripe class="recent-cases-table">
        <el-table-column prop="name" label="用例名称" />
        <el-table-column prop="projectName" label="所属项目" width="150" />
        <el-table-column prop="type" label="类型" width="100" align="center"><template #default="{ row }"><el-tag size="small">{{ getTypeName(row.type) }}</el-tag></template></el-table-column>
        <el-table-column prop="status" label="状态" width="100" align="center"><template #default="{ row }"><el-tag :type="getStatusType(row.status)" size="small">{{ getStatusName(row.status) }}</el-tag></template></el-table-column>
        <el-table-column prop="created_at" label="创建时间" width="180" align="center"><template #default="{ row }">{{ formatDateTime(row.created_at) }}</template></el-table-column>
        <el-table-column label="操作" width="150" align="center"><template #default="{ row }"><el-button type="primary" link size="small" @click="viewDetail(row)">查看详情</el-button></template></el-table-column>
      </el-table>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { Folder, Document, CircleCheck, CircleClose, Help } from '@element-plus/icons-vue'
import { BarChart, LineChart, SuccessRateChart } from '@/components/charts'
import ScheduledTaskBoard from '@/components/ScheduledTaskBoard.vue'
import { getOptimizeStats, type NlpOptimizeStats } from '@/api/nlp'
import { useProjectStore, useCaseStore } from '@/stores'
import { formatDate } from '@/utils'

interface AlertThreshold { weekAvgThreshold: number; weekMinThreshold: number }
const ALERT_STORAGE_KEY = 'case_alert_thresholds'

const loadThreshold = (projectName: string): AlertThreshold | null => {
  try {
    const raw = localStorage.getItem(ALERT_STORAGE_KEY); if (!raw) return null
    const map = JSON.parse(raw) as Record<string, AlertThreshold>
    // 通过项目名称找到对应阈值（localStorage 里 key 是 projectId，通过名称反查）
    const pid = projectStore.projects.find(p => p.name === projectName)?.id
    if (pid && map[pid]) return map[pid]
    return null
  } catch { return null }
}

const router = useRouter()
const projectStore = useProjectStore()
const caseStore = useCaseStore()

const trendProjectId = ref('')
const currentPage = ref(1)

const pcasesByProjectId = (pid: string | undefined) => caseStore.cases.filter(c => (c as any).projectId === pid)
const pnameById = (pid: string) => projectStore.projects.find(p => p.id === pid)?.name || pid

const stats = computed(() => {
  const c = caseStore.cases
  return { totalProjects: projectStore.projects.length, totalCases: c.length, successCount: c.filter(x => x.status === 'SUCCESS').length, failedCount: c.filter(x => x.status === 'FAILED').length }
})

// ── AI 优化采纳率：后端统计（步骤级），拿不到数据时显示 "--" 不影响看板其它部分 ──
const ADOPT_WINDOW_DAYS = 30
const adoption = ref<NlpOptimizeStats | null>(null)
const loadAdoption = async () => {
  try { adoption.value = await getOptimizeStats(ADOPT_WINDOW_DAYS) } catch { adoption.value = null }
}
const pct = (v: number | null | undefined) => (v == null ? '--' : `${v.toFixed(1)}%`)
const todayOptimizeCount = computed(() => adoption.value?.daily.slice(-1)[0]?.optimizeCount ?? 0)

const executionStats = computed(() => projectStore.projects.map(p => {
  const pc = pcasesByProjectId(p.id)
  return { name: p.name, success: pc.filter(c => c.status === 'SUCCESS').length, failed: pc.filter(c => c.status === 'FAILED').length }
}))

const dailyStats = computed(() => {
  const cases = trendProjectId.value ? pcasesByProjectId(trendProjectId.value) : caseStore.cases
  const statsArr: Array<{ date: string; success: number; failed: number }> = []
  for (let i = 6; i >= 0; i--) {
    const date = new Date(); date.setDate(date.getDate() - i)
    const dateStr = `${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
    const dayCases = cases.filter(c => c.createdAt && new Date(c.createdAt).toDateString() === date.toDateString())
    statsArr.push({ date: dateStr, success: dayCases.filter(c => c.status === 'SUCCESS').length, failed: dayCases.filter(c => c.status === 'FAILED').length })
  }
  return statsArr
})

const projectRates = computed(() => projectStore.projects.map(p => {
  const projectCases = pcasesByProjectId(p.id)
  const dayGroups: Record<string, { s: number; f: number }> = {}
  projectCases.forEach(c => {
    if (!c.createdAt) return
    const day = c.createdAt.substring(0, 10)
    if (!dayGroups[day]) dayGroups[day] = { s: 0, f: 0 }
    if (c.status === 'SUCCESS') dayGroups[day].s++
    else if (c.status === 'FAILED') dayGroups[day].f++
  })
  const rates = Object.values(dayGroups).map(g => (g.s + g.f) > 0 ? (g.s / (g.s + g.f)) * 100 : 0)
  const min = rates.length > 0 ? Math.min(...rates) : 0
  const max = rates.length > 0 ? Math.max(...rates) : 0
  const avg = rates.length > 0 ? rates.reduce((a, b) => a + b, 0) / rates.length : 0
  return { name: p.name, min, avg, max }
}))

const projectDetails = computed(() => projectStore.projects.map(p => {
  const pc = pcasesByProjectId(p.id)
  const total = pc.length
  const success = pc.filter(c => c.status === 'SUCCESS').length
  const failed = pc.filter(c => c.status === 'FAILED').length
  const avgRate = total > 0 ? (success / total) * 100 : 0
  // 找到该项目在 projectRates 中的值
  const rateInfo = projectRates.value.find(r => r.name === p.name)
  return {
    projectName: p.name, total, success, failed, avgRate,
    weekAvgRate: rateInfo?.avg ?? 0,
    weekMinRate: rateInfo?.min ?? 0
  }
}))

const recentCases = computed(() => [...caseStore.cases].sort((a, b) => {
  const at = a.createdAt ? new Date(a.createdAt).getTime() : 0
  const bt = b.createdAt ? new Date(b.createdAt).getTime() : 0
  return bt - at
}).slice(0, 5).map(c => ({
  id: c.id, name: (c as any).nlp ? (c as any).nlp.substring(0, 50) : c.id,
  projectName: pnameById((c as any).projectId) || '未知项目', type: 'web', status: c.status || 'pending', created_at: c.createdAt
})))

const fetchData = async () => { try { await caseStore.fetchCases(); await projectStore.fetchProjects() } catch {} }

// 根据阈值决定标签颜色：低于阈值红色，达标绿色，未设置黄色
const getAlertTag = (projectName: string, field: 'avg' | 'min', rate: number) => {
  const t = loadThreshold(projectName)
  const threshold = field === 'avg' ? (t?.weekAvgThreshold ?? 0) : (t?.weekMinThreshold ?? 0)
  const isAvg = field === 'avg'
  if (!t || (isAvg ? !t.weekAvgThreshold : !t.weekMinThreshold)) return 'warning'
  return rate >= threshold ? 'success' : 'danger'
}

const getRateTag = (r: number) => r >= 80 ? 'success' : r >= 60 ? 'warning' : 'danger'
const getTypeName = (t: string) => ({ web: 'Web测试', task: 'Task任务', flow: 'Flow流程' } as any)[t] || t
const getStatusType = (s: string) => ({ SUCCESS: 'success', FAILED: 'danger', RUNNING: 'warning', PENDING: 'info' } as any)[s] || 'info'
const getStatusName = (s: string) => ({ SUCCESS: '成功', FAILED: '失败', RUNNING: '执行中', PENDING: '待执行' } as any)[s] || s
const formatDateTime = (d: string) => d ? formatDate(d, 'YYYY-MM-DD HH:mm') : '-'
const viewDetail = (r: any) => router.push(`/detail/${r.id}`)

// 首页告警检查
const checkHomeAlerts = () => {
  try {
    // 检查今日是否已设置不提醒
    const muteDate = localStorage.getItem('alert_mute_date')
    const today = new Date().toDateString()
    if (muteDate === today) return

    const raw = localStorage.getItem(ALERT_STORAGE_KEY); if (!raw) return
    const map = JSON.parse(raw) as Record<string, AlertThreshold>
    const alerts: string[] = []
    for (const [pid, config] of Object.entries(map)) {
      const pname = projectStore.projects.find(p => p.id === pid)?.name || pid
      const pc = caseStore.cases.filter(c => (c as any).projectId === pid && c.createdAt)
      const sevenDaysAgo = new Date(); sevenDaysAgo.setDate(sevenDaysAgo.getDate() - 7)
      const dayGroups: Record<string, { s: number; f: number }> = {}
      pc.forEach(c => {
        const d = new Date(c.createdAt!); if (d < sevenDaysAgo) return
        const day = c.createdAt!.substring(0, 10)
        if (!dayGroups[day]) dayGroups[day] = { s: 0, f: 0 }
        if (c.status === 'SUCCESS') dayGroups[day].s++
        else if (c.status === 'FAILED') dayGroups[day].f++
      })
      const rates = Object.values(dayGroups).map(g => (g.s + g.f) > 0 ? (g.s / (g.s + g.f)) * 100 : 0)
      const avg = rates.length > 0 ? rates.reduce((a, b) => a + b, 0) / rates.length : 100
      const min = rates.length > 0 ? Math.min(...rates) : 100
      if (config.weekAvgThreshold > 0 && avg < config.weekAvgThreshold) {
        alerts.push(`【${pname}】7日平均成功率 ${avg.toFixed(1)}% 低于阈值 ${config.weekAvgThreshold}%`)
      }
      if (config.weekMinThreshold > 0 && min < config.weekMinThreshold) {
        alerts.push(`【${pname}】7日最低成功率 ${min.toFixed(1)}% 低于阈值 ${config.weekMinThreshold}%`)
      }
    }
    if (alerts.length) {
      ElMessageBox({
        title: '成功率告警',
        message:
          `<div>${alerts.map(a => `<p style="margin:8px 0;color:var(--color-warning);">⚠️ ${a}</p>`).join('')}</div>
           <p style="margin-top:12px;color:var(--color-text-secondary);font-size:12px;">如需修改阈值，请前往【用例管理】→【设置告警】</p>`,
        dangerouslyUseHTMLString: true,
        type: 'warning',
        showCancelButton: true,
        confirmButtonText: '知道了',
        cancelButtonText: '今日不再提醒',
        distinguishCancelAndClose: true,
      }).then(() => {
        // 点击"知道了" — 不做任何事
      }).catch((action) => {
        if (action === 'cancel') {
          localStorage.setItem('alert_mute_date', today)
        }
      })
    }
  } catch {}
}

onMounted(async () => { await fetchData(); checkHomeAlerts(); void loadAdoption() })
</script>

<style lang="scss" scoped>
.adopt-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 28px;
  margin-bottom: 16px;
  padding: 18px 24px;
  border: 1px solid var(--color-border-light);
  border-left: 4px solid var(--el-color-primary);
  border-radius: var(--border-radius-base);
  background: var(--color-bg-card);

  .adopt-main { min-width: 260px; }
  .adopt-label {
    display: flex;
    align-items: center;
    gap: 4px;
    font-size: 14px;
    font-weight: 600;
    color: var(--color-text-primary);
    .adopt-help { font-size: 14px; color: var(--color-text-secondary); cursor: help; }
  }
  .adopt-value {
    font-size: 40px;
    font-weight: 700;
    line-height: 1.15;
    color: var(--el-color-primary);
    &.is-empty { color: var(--color-text-placeholder); }
  }
  .adopt-sub { margin-top: 2px; font-size: 12px; color: var(--color-text-secondary); }

  .adopt-metrics {
    display: flex;
    gap: 32px;
    padding-left: 28px;
    border-left: 1px solid var(--color-border-lighter);
  }
  .adopt-metric {
    display: flex;
    flex-direction: column;
    .num { font-size: 22px; font-weight: 600; line-height: 1.3; color: var(--color-text-primary); }
    .lbl { font-size: 12px; color: var(--color-text-secondary); }
  }

  .adopt-days {
    display: flex;
    align-items: flex-end;
    gap: 8px;
    margin-left: auto;
  }
  .adopt-day {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 4px;
    .adopt-bar {
      width: 22px;
      height: 44px;
      display: flex;
      align-items: flex-end;
      border-radius: 4px;
      background: var(--el-fill-color);
      overflow: hidden;
    }
    .adopt-fill { width: 100%; border-radius: 4px; background: var(--el-color-primary); &.is-none { background: var(--el-color-primary-light-7); } }
    .adopt-day-label { font-size: 11px; color: var(--color-text-secondary); }
  }
}
// 卡片统一为 1px 边框、无阴影；网格用 minmax(0, 1fr) 保证窄屏下不撑破容器
.home-view {
  display: flex;
  flex-direction: column;
  gap: 16px;

  .stats-grid {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 16px;
  }
  .stat-card {
    display: flex;
    align-items: center;
    gap: 14px;
    min-width: 0;
    padding: 20px;
    background: var(--color-bg-card);
    border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-large);

    .stat-icon {
      flex: none;
      width: 44px;
      height: 44px;
      display: grid;
      place-items: center;
      border-radius: var(--border-radius-base);
      font-size: 22px;
      &.projects { color: var(--el-color-primary); background: var(--el-color-primary-light-9); }
      &.cases { color: var(--el-color-warning); background: var(--el-color-warning-light-9); }
      &.success { color: var(--el-color-success); background: var(--el-color-success-light-9); }
      &.failed { color: var(--el-color-danger); background: var(--el-color-danger-light-9); }
    }
    .stat-info {
      min-width: 0;
      .stat-value {
        font-size: 26px;
        font-weight: 600;
        line-height: 1.2;
        color: var(--color-text-primary);
        font-variant-numeric: tabular-nums;
      }
      .stat-label { margin-top: 2px; font-size: 13px; color: var(--color-text-secondary); }
    }
  }

  .charts-grid {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 16px;
    // 带表格的一行：表格列多，给它更多宽度，避免 1440 宽度下出现横向滚动
    &.is-wide-table { grid-template-columns: minmax(0, 5fr) minmax(0, 7fr); }
  }
  .chart-card {
    min-width: 0;
    padding: 20px;
    background: var(--color-bg-card);
    border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-large);

    .chart-title {
      margin: 0 0 12px;
      font-size: 15px;
      font-weight: 600;
      line-height: 24px;
      color: var(--color-text-primary);
    }
    .chart-title-row {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 12px;
      margin-bottom: 12px;
      .chart-title { margin-bottom: 0; }
      .chart-select { width: 160px; }
      .help-icon { color: var(--color-text-placeholder); cursor: help; &:hover { color: var(--color-text-secondary); } }
    }
    .success-count { color: var(--el-color-success); }
    .failed-count { color: var(--el-color-danger); }
  }
}
</style>
