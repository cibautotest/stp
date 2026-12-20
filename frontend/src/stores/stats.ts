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
          // 后端返回的是脱敏占位（****xxxx），不能回传；留空=不修改
          execApiKey: (res as any).execApiKey || '',
          execModelName: (res as any).execModelName || '',
          execModelFamily: (res as any).execModelFamily || ''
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
        // 模型名称留空即清除执行模型（后端按空串识别）
        execModelName: config.execModelName?.trim() ?? '',
        execModelFamily: config.execModelFamily?.trim() ?? ''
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
      // aiConfig.apiKey 是后端脱敏占位（****xxxx），不能回传；留空=不修改，后端保留原 key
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
