import request from './axios'

/** 定时任务（列表/详情） */
export interface ScheduledTaskView {
  id: string
  projectId: string
  projectName?: string
  name: string
  description?: string
  targetType: 'PLAN' | 'CASE' | string
  planId?: string | null
  planName?: string | null
  caseCount?: number
  caseNames?: string[]
  caseIds?: string[]
  cronExpression: string
  cronDescription?: string
  environmentId?: string | null
  environmentName?: string | null
  enabled: boolean
  lastRunAt?: string | null
  lastRunStatus?: string | null
  lastBatchId?: string | null
  lastSkippedAt?: string | null
  lastError?: string | null
  nextFireTimes?: string[]
  createdAt?: string
  updatedAt?: string
}

/** 创建/更新定时任务请求 */
export interface ScheduledTaskPayload {
  projectId: string
  name: string
  description?: string
  targetType: 'PLAN' | 'CASE'
  planId?: string | null
  caseIds?: string[]
  cronExpression: string
  environmentId?: string | null
  enabled?: boolean
}

/** 运行实例 */
export interface ScheduledTaskRunView {
  id: string
  taskId: string
  taskName?: string
  batchId?: string | null
  triggerSource: 'CRON' | 'MANUAL' | string
  status: 'RUNNING' | 'SUCCESS' | 'FAILED' | 'SKIPPED' | 'NO_CASES' | string
  totalCases?: number
  successCount?: number
  failedCount?: number
  triggerTime?: string
  finishedAt?: string
  duration?: number
  errorMessage?: string | null
  mergedReportUrl?: string | null
}

/** 首页看板 */
export interface ScheduledTaskOverview {
  running: ScheduledRunningTask[]
  upcoming: ScheduledUpcomingTask[]
  recentFailed: ScheduledRecentFailure[]
}

export interface ScheduledRunningTask {
  runId: string
  taskId: string
  taskName: string
  targetType: string
  projectId?: string
  projectName?: string
  batchId?: string | null
  triggerSource: string
  total: number
  success: number
  failed: number
  runningCount: number
  triggerTime?: string
  elapsedSeconds?: number
}

export interface ScheduledUpcomingTask {
  taskId: string
  taskName: string
  targetType: string
  projectName?: string
  cronDescription?: string
  nextFireTime?: string
}

export interface ScheduledRecentFailure {
  runId: string
  taskId: string
  taskName: string
  batchId?: string | null
  status: string
  message?: string | null
  triggerTime?: string
}

/** cron 预览 */
export interface CronPreview {
  cronExpression: string
  description: string
  nextTimes: string[]
}

/**
 * 响应拦截器已把 AxiosResponse 解包成 data，但 axios 的类型仍标成 AxiosResponse，
 * 这里统一收敛一次类型（与项目内 `const res: any` 的旧写法等价，但保留调用方类型提示）。
 */
const unwrap = <T>(promise: unknown): Promise<T> => promise as unknown as Promise<T>

export const getScheduledTasks = (projectId?: string) => {
  const params: Record<string, string> = {}
  if (projectId) params.projectId = projectId
  return unwrap<ScheduledTaskView[]>(request.get('/platform/schedule-tasks', { params }))
}

export const getScheduledTask = (id: string) =>
  unwrap<ScheduledTaskView>(request.get(`/platform/schedule-tasks/${id}`))

export const createScheduledTask = (data: ScheduledTaskPayload) =>
  unwrap<ScheduledTaskView>(request.post('/platform/schedule-tasks', data))

export const updateScheduledTask = (id: string, data: ScheduledTaskPayload) =>
  unwrap<ScheduledTaskView>(request.put(`/platform/schedule-tasks/${id}`, data))

export const deleteScheduledTask = (id: string) =>
  request.delete(`/platform/schedule-tasks/${id}`)

export const toggleScheduledTask = (id: string, enabled: boolean) =>
  unwrap<ScheduledTaskView>(request.post(`/platform/schedule-tasks/${id}/toggle`, null, { params: { enabled } }))

export const runScheduledTaskNow = (id: string) =>
  unwrap<ScheduledTaskRunView>(request.post(`/platform/schedule-tasks/${id}/run`))

export const getScheduledTaskRuns = (id: string, limit = 20) =>
  unwrap<ScheduledTaskRunView[]>(request.get(`/platform/schedule-tasks/${id}/runs`, { params: { limit } }))

export const getScheduledTaskOverview = () =>
  unwrap<ScheduledTaskOverview>(request.get('/platform/schedule-tasks/overview'))

/** cron 预览：默认不弹全局错误提示（表单内实时校验，由调用方展示） */
export const previewCron = (cronExpression: string, count = 5) =>
  unwrap<CronPreview>(request.get('/platform/schedule-tasks/cron-preview', {
    params: { cronExpression, count },
    skipErrorToast: true
  }))
