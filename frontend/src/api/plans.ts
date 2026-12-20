import request from './axios'
import type { PageResult, PlanReport, TestCase } from '@/types'

export interface TestPlan {
  id: string
  projectId: string
  name: string
  description?: string
  status: string
  /** 计划执行配置 JSON；存在时覆盖计划内用例自己的执行配置 */
  executionConfig?: string | null
  createdBy?: number
  createdAt?: string
  updatedAt?: string
  lastExecutedAt?: string
  lastExecutionResult?: string
  lastBatchId?: string
  lastReportId?: number | null
}

export interface PlanOverview {
  plan: TestPlan
  createdByName?: string | null
  caseCount: number
  lastReport?: PlanReport | null
}

export interface PlanCaseQueryParams {
  page?: number
  size?: number
  directoryId?: string
  keyword?: string
}

/**
 * 获取测试计划列表（支持按项目筛选）
 */
export function getPlans(projectId?: string) {
  const params: Record<string, string> = {}
  if (projectId) params.projectId = projectId
  return request.get<TestPlan[]>('/platform/plans', { params })
}

/**
 * 获取计划详情
 */
export function getPlanById(id: string) {
  return request.get<TestPlan>(`/platform/plans/${id}`)
}

/**
 * 创建测试计划
 */
export function createPlan(data: {
  name: string
  projectId: string
  description?: string
  caseIds?: string[]
}) {
  return request.post<TestPlan>('/platform/plans', data)
}

/**
 * 更新测试计划
 */
export function updatePlan(id: string, data: Partial<TestPlan>) {
  return request.put<TestPlan>(`/platform/plans/${id}`, data)
}

/**
 * 部分更新计划信息（名称 / 描述，只更新传入字段）
 */
export function updatePlanInfo(id: string, data: { name?: string; description?: string }) {
  return request.patch<TestPlan>(`/platform/plans/${id}`, data)
}

/**
 * 计划概览：计划信息 + 创建人 + 关联用例数 + 最近一次计划报告
 */
export function getPlanOverview(id: string) {
  return request.get<PlanOverview>(`/platform/plans/${id}/overview`)
}

/**
 * 计划已关联用例分页（按关联顺序；目录含子目录）
 */
export function getPlanCasesPaged(id: string, params: PlanCaseQueryParams = {}) {
  return request.get<PageResult<TestCase>>(`/platform/plans/${id}/cases/paged`, { params })
}

/**
 * 项目下尚未关联到该计划的用例分页（目录含子目录）
 */
export function getPlanUnassociatedCases(id: string, params: PlanCaseQueryParams = {}) {
  return request.get<PageResult<TestCase>>(`/platform/plans/${id}/cases/unassociated`, { params })
}

/**
 * 更新测试计划执行配置（executionConfig 为空串表示清除配置）
 */
export function updatePlanExecutionConfig(id: string, executionConfig: string) {
  return request.put<TestPlan>(`/platform/plans/${id}/execution-config`, { executionConfig })
}

/**
 * 删除测试计划
 */
export function deletePlan(id: string) {
  return request.delete(`/platform/plans/${id}`)
}

/**
 * 获取计划内的用例列表
 */
export function getPlanCases(planId: string) {
  return request.get<any[]>(`/platform/plans/${planId}/cases`)
}

/**
 * 向计划添加用例
 */
export function addCasesToPlan(planId: string, caseIds: string[]) {
  return request.post(`/platform/plans/${planId}/cases`, { caseIds })
}

/**
 * 从计划移除用例
 */
export function removeCaseFromPlan(planId: string, caseId: string) {
  return request.delete(`/platform/plans/${planId}/cases/${caseId}`)
}

/** 执行计划返回 */
export interface PlanExecuteResult {
  batchId: string
  planReportId: number
  totalCases: number
  message: string
}

/**
 * 执行测试计划（串行执行所有用例）
 * @param environmentId 本次执行所用环境（空 → 各用例项目的当前环境）
 */
export function executePlan(planId: string, environmentId?: string | null) {
  return request.post<PlanExecuteResult>(`/platform/plans/${planId}/execute`, { environmentId: environmentId || undefined })
}
