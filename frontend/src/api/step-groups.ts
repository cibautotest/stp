import request from './axios'

/** 步骤组资产（项目级可复用步骤片段） */
export interface StepGroup {
  id?: string
  projectId?: string
  name?: string
  description?: string
  /** 有序步骤 JSON 数组字符串（可含嵌套 group/ref） */
  steps?: string
  /** 入参声明 JSON 数组字符串 [{name,type,def,required}] */
  params?: string
  /** 出参映射 JSON 数组字符串 [{name,from}] */
  outputs?: string
  version?: number
  createdBy?: number
  updatedBy?: number
  createdAt?: string
  updatedAt?: string
}

export interface StepGroupVersion {
  id: string
  groupId: string
  version: number
  name?: string
  description?: string
  steps?: string
  params?: string
  outputs?: string
  createdBy?: number
  createdAt?: string
}

export interface StepGroupImpact { caseId: string; caseName: string }

export const getStepGroups = (projectId: string) =>
  request.get<StepGroup[]>('/platform/step-groups', { params: { projectId } })

export const getStepGroup = (id: string) =>
  request.get<StepGroup>(`/platform/step-groups/${encodeURIComponent(id)}`)

export const createStepGroup = (data: StepGroup) =>
  request.post<StepGroup>('/platform/step-groups', data)

export const updateStepGroup = (id: string, data: Partial<StepGroup>) =>
  request.put<StepGroup>(`/platform/step-groups/${encodeURIComponent(id)}`, data)

export const deleteStepGroup = (id: string) =>
  request.delete(`/platform/step-groups/${encodeURIComponent(id)}`)

export const getStepGroupVersions = (id: string) =>
  request.get<StepGroupVersion[]>(`/platform/step-groups/${encodeURIComponent(id)}/versions`)

export const rollbackStepGroup = (id: string, version: number) =>
  request.post<StepGroup>(`/platform/step-groups/${encodeURIComponent(id)}/rollback`, { version })

export const getStepGroupImpact = (id: string) =>
  request.get<StepGroupImpact[]>(`/platform/step-groups/${encodeURIComponent(id)}/impact`)

export const forkStepGroup = (id: string, targetProjectId: string) =>
  request.post<StepGroup>(`/platform/step-groups/${encodeURIComponent(id)}/fork`, { targetProjectId })