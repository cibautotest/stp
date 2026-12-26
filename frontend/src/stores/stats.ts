import { defineStore } from 'pinia'
import { ref } from 'vue'
import type { AIConfig } from '@/types'
import { getAIConfig, saveAIConfig } from '@/api'

export const useConfigStore = defineStore('config', () => {
  const aiConfig = ref<AIConfig>({
    baseUrl: '',
    apiKey: '',
    modelName: '',
    modelFamily: '',
    browserMode: 'headless',
    codeScreenshotMode: 'ERROR'
  })
  const loading = ref(false)

  const fetchAIConfig = async () => {
    loading.value = true
    try {
      const res = await getAIConfig()
      if (res) {
        aiConfig.value = {
          baseUrl: (res as any).baseUrl || '',
          apiKey: (res as any).apiKey || '',
          modelName: (res as any).modelName || '',
          modelFamily: (res as any).modelFamily || '',
          browserMode: (res as any).browserHeadless === false ? 'headful' : 'headless',
          codeScreenshotMode: (res as any).codeScreenshotMode === 'ALL' ? 'ALL' : 'ERROR',
          execBaseUrl: (res as any).execBaseUrl || '',
          // API Key 明文返回，直接回填便于复制；留空保存时后端保留原 key
          execApiKey: (res as any).execApiKey || '',
          execModelName: (res as any).execModelName || '',
          execModelFamily: (res as any).execModelFamily || '',
          visionBaseUrl: (res as any).visionBaseUrl || '',
          // 视觉识别模型 API Key 同样明文回填
          visionApiKey: (res as any).visionApiKey || '',
          visionModelName: (res as any).visionModelName || '',
          visionModelFamily: (res as any).visionModelFamily || ''
        }
      }
    } catch (error) {
      console.error('获取配置失败:', error)
    } finally {
      loading.value = false
    }
  }

  const updateAIConfig = async (config: AIConfig) => {
    try {
      await saveAIConfig({
        baseUrl: config.baseUrl,
        apiKey: config.apiKey,
        modelName: config.modelName,
        modelFamily: config.modelFamily,
        browserHeadless: config.browserMode === 'headless',
        codeScreenshotMode: config.codeScreenshotMode === 'ALL' ? 'ALL' : 'ERROR',
        execBaseUrl: config.execBaseUrl?.trim() ?? '',
        execApiKey: config.execApiKey?.trim() ?? '',
        // 模型名称留空即清除执行规划模型（后端按空串识别）
        execModelName: config.execModelName?.trim() ?? '',
        execModelFamily: config.execModelFamily?.trim() ?? '',
        visionBaseUrl: config.visionBaseUrl?.trim() ?? '',
        visionApiKey: config.visionApiKey?.trim() ?? '',
        // 视觉识别模型名称留空即清除；执行规划模型未配置时执行沿用视觉识别模型
        visionModelName: config.visionModelName?.trim() ?? '',
        visionModelFamily: config.visionModelFamily?.trim() ?? ''
      })
      aiConfig.value = { ...config }
      return true
    } catch (error) {
      console.error('保存配置失败:', error)
      return false
    }
  }

  const updateBrowserMode = async (mode: 'headless' | 'headful') => {
    try {
      const config = { ...aiConfig.value, browserMode: mode }
      // 只切换浏览器模式时不下发密钥，留空保存后端保留原 key
      await saveAIConfig({
        baseUrl: config.baseUrl,
        apiKey: '',
        modelName: config.modelName,
        modelFamily: config.modelFamily,
        browserHeadless: mode === 'headless',
        codeScreenshotMode: config.codeScreenshotMode === 'ALL' ? 'ALL' : 'ERROR'
      })
      aiConfig.value = { ...config, browserMode: mode }
      return true
    } catch (error) {
      console.error('保存浏览器模式失败:', error)
      return false
    }
  }

  return {
    aiConfig,
    loading,
    fetchAIConfig,
    updateAIConfig,
    updateBrowserMode
  }
})
