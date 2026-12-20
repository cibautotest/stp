import request from './axios'
import type { ApiResponse, EngineImageVersion, ExecutionNode, NodeCreatePayload, NodeCreateResult } from '@/types'

// 执行节点列表（不含凭证）
export const getExecutionNodes = () => {
  return request.get<ExecutionNode[]>('/platform/nodes')
}

// 创建执行节点；凭证只在本次响应里返回一次
export const createExecutionNode = (data: NodeCreatePayload) => {
  return request.post<NodeCreateResult>('/platform/nodes', data)
}

// 启用 / 禁用节点
export const setExecutionNodeEnabled = (id: string, enabled: boolean) => {
  return request.put<ApiResponse>(`/platform/nodes/${id}/enabled`, { enabled })
}

// 引擎镜像历史（新的在前）
export const getEngineImages = () => {
  return request.get<EngineImageVersion[]>('/platform/nodes/engine-images')
}

// 配置执行引擎镜像（设为当前镜像）
export const publishEngineImage = (data: { image: string }) => {
  return request.post<EngineImageVersion>('/platform/nodes/engine-images', data)
}

// 取消执行（平台节点链路：取消所属的整个执行单元）
export const cancelExecution = (executionId: string) => {
  return request.post<ApiResponse>(`/platform/execute/${executionId}/cancel`)
}
