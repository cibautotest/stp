import { defineStore } from 'pinia'
import { ref } from 'vue'
import {
  getScheduledTasks,
  deleteScheduledTask,
  toggleScheduledTask,
  getScheduledTaskOverview
} from '@/api/schedule'
import type { ScheduledTaskView, ScheduledTaskOverview } from '@/api/schedule'

const emptyOverview = (): ScheduledTaskOverview => ({ running: [], upcoming: [], recentFailed: [] })

export const useScheduleStore = defineStore('schedule', () => {
  const tasks = ref<ScheduledTaskView[]>([])
  const overview = ref<ScheduledTaskOverview>(emptyOverview())
  const loading = ref(false)

  async function fetchTasks(projectId?: string) {
    loading.value = true
    try {
      const res = await getScheduledTasks(projectId)
      tasks.value = Array.isArray(res) ? res : []
    } catch {
      tasks.value = []
    } finally {
      loading.value = false
    }
  }

  async function fetchOverview() {
    try {
      const res = await getScheduledTaskOverview()
      overview.value = {
        running: Array.isArray(res?.running) ? res.running : [],
        upcoming: Array.isArray(res?.upcoming) ? res.upcoming : [],
        recentFailed: Array.isArray(res?.recentFailed) ? res.recentFailed : []
      }
    } catch {
      // 看板静默失败：保持上一次数据，避免首页轮询弹错误提示
    }
    return overview.value
  }

  async function removeTask(id: string) {
    await deleteScheduledTask(id)
    tasks.value = tasks.value.filter(t => t.id !== id)
  }

  async function toggleTask(id: string, enabled: boolean) {
    const res = await toggleScheduledTask(id, enabled)
    const idx = tasks.value.findIndex(t => t.id === id)
    if (idx !== -1 && res) tasks.value[idx] = res
    return res
  }

  return {
    tasks,
    overview,
    loading,
    fetchTasks,
    fetchOverview,
    removeTask,
    toggleTask
  }
})
