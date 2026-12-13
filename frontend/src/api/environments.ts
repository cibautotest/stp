import request from './axios'
import type { Environment } from '@/types'

// ── 项目测试环境（变量表） ──
export const getEnvironments = (projectId: string) =>
  request.get<Environment[]>('/platform/environments', { params: { projectId } })

export const createEnvironment = (data: Omit<Environment, 'id'>) =>
  request.post<Environment>('/platform/environments', data)

export const updateEnvironment = (id: string, data: Partial<Environment>) =>
  request.put<Environment>(`/platform/environments/${encodeURIComponent(id)}`, data)

/** 往环境里新增一个顶层变量（AI 优化的"新变量建议"确认后调用）；重名 / 变量名非法返回 400 */
export const addEnvironmentVariable = (id: string, name: string, value: string) =>
  request.post<Environment>(`/platform/environments/${encodeURIComponent(id)}/variables`, { name, value })

export const deleteEnvironment = (id: string) =>
  request.delete(`/platform/environments/${encodeURIComponent(id)}`)
