import request from './axios'
import type { Environment } from '@/types'

// ── 项目测试环境（变量表） ──
export const getEnvironments = (projectId: string) =>
  request.get<Environment[]>('/platform/environments', { params: { projectId } })

export const createEnvironment = (data: Omit<Environment, 'id'>) =>
  request.post<Environment>('/platform/environments', data)

export const updateEnvironment = (id: string, data: Partial<Environment>) =>
  request.put<Environment>(`/platform/environments/${encodeURIComponent(id)}`, data)

export const deleteEnvironment = (id: string) =>
  request.delete(`/platform/environments/${encodeURIComponent(id)}`)
