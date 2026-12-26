<template>
  <div class="config-view">
    <el-row :gutter="20">
      <!-- 参数配置 -->
      <el-col :span="16">
        <div class="config-card">
          <h3 class="card-title">
            <el-icon><Cpu /></el-icon>
            AI配置
          </h3>
          <el-form
            ref="formRef"
            :model="formData"
            label-width="120px"
            class="config-form"
          >
            <el-form-item label="Base URL" prop="baseUrl">
              <template #label>
                <span>
                  Base URL
                  <el-tooltip content="Base URL 是 API 的基础地址，通常由模型提供商提供" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.baseUrl"
                placeholder="例如: https://api.openai.com/v1"
              />
            </el-form-item>
            <el-form-item label="API Key" prop="apiKey">
              <template #label>
                <span>
                  API Key
                  <el-tooltip content="API Key 是访问 AI 服务的凭证，请妥善保管" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.apiKey"
                placeholder="输入或粘贴 API Key"
              />
            </el-form-item>
            <el-form-item label="模型名称" prop="modelName">
              <template #label>
                <span>
                  模型名称
                  <el-tooltip content="指定 AI 模型的名称，请根据模型提供商文档填写" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.modelName"
                placeholder="例如: gpt-4, gpt-3.5-turbo"
              />
            </el-form-item>
            <el-form-item label="模型家族" prop="modelFamily">
              <template #label>
                <span>
                  模型家族
                  <el-tooltip content="选择模型所属的家族，不同家族模型特性不同" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-select v-model="formData.modelFamily" placeholder="选择模型家族" class="full-width">
                <el-option label="GPT" value="gpt" />
                <el-option label="Claude" value="claude" />
                <el-option label="Gemini" value="gemini" />
                <el-option label="其他" value="other" />
              </el-select>
            </el-form-item>
            <el-divider content-position="left">视觉识别模型（优先配置）</el-divider>
            <el-form-item>
              <el-alert
                type="info"
                :closable="false"
                show-icon
                title="视觉识别模型用于页面元素定位（视觉定位）与视觉识别，是执行的基础模型。可单独配置；与执行规划模型都留空时不下发，执行端使用自身的模型配置。"
              />
            </el-form-item>
            <el-form-item label="Base URL" prop="visionBaseUrl">
              <template #label>
                <span>
                  Base URL
                  <el-tooltip content="视觉识别模型的 API 基础地址" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.visionBaseUrl"
                placeholder="例如: https://dashscope.aliyuncs.com/compatible-mode/v1"
              />
            </el-form-item>
            <el-form-item label="API Key" prop="visionApiKey">
              <template #label>
                <span>
                  API Key
                  <el-tooltip content="视觉识别模型的访问凭证，会随执行请求下发给执行端" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.visionApiKey"
                placeholder="输入或粘贴 API Key"
              />
            </el-form-item>
            <el-form-item label="模型名称" prop="visionModelName">
              <template #label>
                <span>
                  模型名称
                  <el-tooltip content="视觉定位与视觉识别使用的模型；未配置执行规划模型时，任务规划也使用该模型" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.visionModelName"
                placeholder="例如: qwen-vl-max"
              />
            </el-form-item>
            <el-form-item label="模型家族" prop="visionModelFamily">
              <template #label>
                <span>
                  模型家族
                  <el-tooltip content="Midscene 的模型家族标识，可以选择常用值，也可以直接输入其他值" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-select
                v-model="formData.visionModelFamily"
                filterable
                allow-create
                default-first-option
                placeholder="选择或输入模型家族"
                class="full-width"
              >
                <el-option v-for="family in execModelFamilies" :key="family" :label="family" :value="family" />
              </el-select>
            </el-form-item>
            <el-divider content-position="left">执行规划模型（可选）</el-divider>
            <el-form-item>
              <el-alert
                type="info"
                :closable="false"
                show-icon
                title="执行规划模型在执行端负责任务规划，需要支持视觉理解。留空则沿用视觉识别模型；两者都留空时不下发，执行端使用自身的模型配置。"
              />
            </el-form-item>
            <el-form-item label="Base URL" prop="execBaseUrl">
              <template #label>
                <span>
                  Base URL
                  <el-tooltip content="执行规划模型的 API 基础地址" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.execBaseUrl"
                placeholder="例如: https://dashscope.aliyuncs.com/compatible-mode/v1"
              />
            </el-form-item>
            <el-form-item label="API Key" prop="execApiKey">
              <template #label>
                <span>
                  API Key
                  <el-tooltip content="执行规划模型的访问凭证，会随执行请求下发给执行端" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.execApiKey"
                placeholder="输入或粘贴 API Key"
              />
            </el-form-item>
            <el-form-item label="模型名称" prop="execModelName">
              <template #label>
                <span>
                  模型名称
                  <el-tooltip content="执行规划时使用的模型；留空表示沿用视觉识别模型" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-input
                v-model="formData.execModelName"
                placeholder="例如: qwen3-vl-plus（留空沿用视觉识别模型）"
              />
            </el-form-item>
            <el-form-item label="模型家族" prop="execModelFamily">
              <template #label>
                <span>
                  模型家族
                  <el-tooltip content="Midscene 的模型家族标识，可以选择常用值，也可以直接输入其他值" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-select
                v-model="formData.execModelFamily"
                filterable
                allow-create
                default-first-option
                placeholder="选择或输入模型家族"
                class="full-width"
              >
                <el-option v-for="family in execModelFamilies" :key="family" :label="family" :value="family" />
              </el-select>
            </el-form-item>
            <el-form-item label="代码执行截图" prop="codeScreenshotMode">
              <template #label>
                <span>
                  代码执行截图
                  <el-tooltip content="CODE 执行模式的步骤截图策略：仅错误=只在失败/AI兜底步骤截图（报告小）；全步骤=每步都截图便于人工审读（报告较大）" placement="top">
                    <el-icon class="tip-icon"><InfoFilled /></el-icon>
                  </el-tooltip>
                </span>
              </template>
              <el-select v-model="formData.codeScreenshotMode" class="full-width">
                <el-option label="仅错误步骤（默认）" value="ERROR" />
                <el-option label="全步骤截图" value="ALL" />
              </el-select>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" :loading="saving" @click="handleSave">
                <el-icon><Check /></el-icon>
                保存配置
              </el-button>
              <el-button @click="handleReset">
                <el-icon><RefreshLeft /></el-icon>
                重置
              </el-button>
            </el-form-item>
          </el-form>
        </div>
      </el-col>

      <!-- 浏览器模式 -->
      <el-col :span="8">
        <div class="config-card">
          <h3 class="card-title">
            <el-icon><Monitor /></el-icon>
            浏览器模式
            <el-tooltip content="Headless 适合自动化测试执行更快，Headful 适合调试可观察浏览器操作" placement="top">
              <el-icon class="tip-icon"><InfoFilled /></el-icon>
            </el-tooltip>
          </h3>
          <div class="browser-mode">
            <el-radio-group v-model="browserMode" class="mode-group">
              <el-radio-button label="headless" class="mode-btn">
                <div class="mode-option">
                  <el-icon class="mode-icon"><Monitor /></el-icon>
                  <div class="mode-info">
                    <span class="mode-name">Headless</span>
                    <span class="mode-desc">无头模式，不显示窗口</span>
                  </div>
                </div>
              </el-radio-button>
              <el-radio-button label="headful" class="mode-btn">
                <div class="mode-option">
                  <el-icon class="mode-icon"><View /></el-icon>
                  <div class="mode-info">
                    <span class="mode-name">Headful</span>
                    <span class="mode-desc">有头模式，显示窗口</span>
                  </div>
                </div>
              </el-radio-button>
            </el-radio-group>
            <el-button
              type="primary"
              :loading="savingBrowser"
              class="save-mode-btn"
              @click="handleSaveBrowserMode"
            >
              保存模式
            </el-button>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Cpu, Monitor, View, Check, RefreshLeft, InfoFilled } from '@element-plus/icons-vue'
import { useConfigStore } from '@/stores'

const configStore = useConfigStore()

// 表单数据
const formData = reactive({
  baseUrl: '',
  apiKey: '',
  modelName: '',
  modelFamily: '',
  codeScreenshotMode: 'ERROR' as 'ERROR' | 'ALL',
  execBaseUrl: '',
  execApiKey: '',
  execModelName: '',
  execModelFamily: '',
  visionBaseUrl: '',
  visionApiKey: '',
  visionModelName: '',
  visionModelFamily: ''
})

// 执行规划模型 / 视觉识别模型家族：Midscene 常用家族标识，可手填
const execModelFamilies = ['qwen3-vl', 'qwen-vl', 'doubao-vision', 'ui-tars', 'gemini', 'gpt', 'claude']

// 浏览器模式
const browserMode = ref<'headless' | 'headful'>('headless')

// 状态
const saving = ref(false)
const savingBrowser = ref(false)
const formRef = ref()

// 加载配置
const loadConfig = async () => {
  await configStore.fetchAIConfig()
  const config = configStore.aiConfig

  formData.baseUrl = config.baseUrl || ''
  // API Key 明文回填，便于直接复制；留空保存时后端保留原 key
  formData.apiKey = config.apiKey || ''
  formData.modelName = config.modelName || ''
  formData.modelFamily = config.modelFamily || ''
  formData.codeScreenshotMode = config.codeScreenshotMode === 'ALL' ? 'ALL' : 'ERROR'
  browserMode.value = config.browserMode || 'headless'
  formData.execBaseUrl = config.execBaseUrl || ''
  formData.execApiKey = config.execApiKey || ''
  formData.execModelName = config.execModelName || ''
  formData.execModelFamily = config.execModelFamily || ''
  formData.visionBaseUrl = config.visionBaseUrl || ''
  formData.visionApiKey = config.visionApiKey || ''
  formData.visionModelName = config.visionModelName || ''
  formData.visionModelFamily = config.visionModelFamily || ''
}

// 保存AI配置
const handleSave = async () => {
  if (formData.visionModelName.trim()) {
    if (!formData.visionBaseUrl.trim()) {
      ElMessage.warning('请填写视觉识别模型 Base URL')
      return
    }
  }
  saving.value = true
  try {
    const success = await configStore.updateAIConfig({
      ...formData,
      apiKey: formData.apiKey.trim(),
      browserMode: browserMode.value,
      codeScreenshotMode: formData.codeScreenshotMode
    })
    if (success) {
      ElMessage.success('配置保存成功')
      await loadConfig()
    }
  } catch (error) {
    ElMessage.error('保存失败')
  } finally {
    saving.value = false
  }
}

// 保存浏览器模式
const handleSaveBrowserMode = async () => {
  savingBrowser.value = true
  try {
    const success = await configStore.updateBrowserMode(browserMode.value)
    if (success) {
      ElMessage.success('浏览器模式保存成功')
    }
  } catch (error) {
    ElMessage.error('保存失败')
  } finally {
    savingBrowser.value = false
  }
}

// 重置
const handleReset = () => {
  formData.baseUrl = ''
  formData.apiKey = ''
  formData.modelName = ''
  formData.modelFamily = ''
  formData.execBaseUrl = ''
  formData.execApiKey = ''
  formData.execModelName = ''
  formData.execModelFamily = ''
  formData.visionBaseUrl = ''
  formData.visionApiKey = ''
  formData.visionModelName = ''
  formData.visionModelFamily = ''
}

// 初始化
onMounted(() => {
  loadConfig()
})
</script>

<style lang="scss" scoped>
.config-view {
  :deep(.el-row) {
    display: flex;
    flex-wrap: wrap;
    .el-col { display: flex; }
  }
  .config-card {
    flex: 1;
    display: flex;
    flex-direction: column;
    background: var(--color-bg-card);
    border-radius: var(--border-radius-large);
    padding: 24px;
    border: 1px solid var(--color-border-lighter);

    &.mt-20 {
      margin-top: 20px;
    }

    .card-title {
      display: flex;
      align-items: center;
      gap: 8px;
      font-size: 18px;
      font-weight: 600;
      color: var(--color-text-primary);
      margin-bottom: 24px;
      padding-bottom: 16px;
      border-bottom: 1px solid var(--color-border-lighter);

      .el-icon {
        color: var(--el-color-primary);
      }

      .tip-icon {
        color: var(--el-color-primary);
        cursor: help;
        font-size: 16px;
      }
    }

    .config-form {
      :deep(.el-form-item__label) {
        font-weight: 500;
      }

      .full-width {
        width: 100%;
      }

      .tip-icon {
        color: var(--el-color-primary);
        margin-left: 4px;
        cursor: help;
        font-size: 14px;
      }
    }

    .browser-mode {
      display: flex;
      flex-direction: column;
      height: 100%;

      .mode-group {
        display: flex;
        flex-direction: column;
        gap: 16px;
        width: 100%;
        flex: 1;
        padding: 4px 0;

        :deep(.el-radio-button) {
          width: 100%;

          .el-radio-button__inner {
            padding: 20px;
            // 选中态只靠边框和浅底表达，不用渐变、光晕和位移
            border: 1px solid var(--color-border-base);
            border-radius: var(--border-radius-large) !important;
            width: 100%;
            height: auto;
            display: flex;
            align-items: center;
            transition: border-color var(--duration-fast) var(--ease-standard), background-color var(--duration-fast) var(--ease-standard);
            background: var(--color-bg-card);
            box-shadow: none;

            &:hover {
              border-color: var(--el-color-primary-light-5);
              box-shadow: none;
              transform: none;
            }
          }

          &.is-active .el-radio-button__inner {
            border-color: var(--el-color-primary-light-5);
            background: var(--el-color-primary-light-9);
            box-shadow: none;
            transform: none;
          }
        }

        .mode-option {
          display: flex;
          align-items: center;
          gap: 16px;
          padding: 2px 0;
          width: 100%;

          .mode-icon {
            font-size: 36px;
            color: var(--el-color-primary);
            flex-shrink: 0;
            background: var(--el-color-primary-light-9);
            padding: 8px;
            border-radius: var(--border-radius-base);
          }

          .mode-info {
            display: flex;
            flex-direction: column;
            gap: 6px;

            .mode-name {
              font-weight: 600;
              font-size: 17px;
              color: var(--color-text-primary);
            }

            .mode-desc {
              font-size: 13px;
              color: var(--color-text-secondary);
              line-height: 1.4;
            }
          }
        }
      }

      .save-mode-btn {
        margin-top: 16px;
        width: 100%;
        height: 44px;
        font-size: 15px;
        font-weight: 500;
        border-radius: 10px;
      }
    }


  }
}
</style>
