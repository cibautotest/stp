import request from './axios'

// 获取AI配置 - 后端端点：GET /api/config
export const getAIConfig = () => {
  return request.get<any>('/config')
}

// 保存AI配置 - 后端端点：POST /api/config
export const saveAIConfig = (data: {
  baseUrl: string
  apiKey: string
  modelName: string
  modelFamily: string
  browserHeadless: boolean
  /** CODE 执行步骤截图模式：ERROR=仅失败/AI兜底步骤（默认），ALL=全步骤截图 */
  codeScreenshotMode?: 'ERROR' | 'ALL'
  /** 执行规划模型（可选）：execModelName 为空串表示清除；execApiKey 留空表示沿用已保存的密钥；不传表示不修改 */
  execBaseUrl?: string
  execApiKey?: string
  execModelName?: string
  execModelFamily?: string
  /** 视觉识别模型（优先配置，可选）：可独立配置；visionModelName 为空串表示清除；visionApiKey 留空表示沿用已保存的密钥；不传表示不修改 */
  visionBaseUrl?: string
  visionApiKey?: string
  visionModelName?: string
  visionModelFamily?: string
}) => {
  return request.post<{ success: boolean }>('/config', data)
}
