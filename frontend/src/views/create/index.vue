<template>
  <div class="create-view">
    <div class="create-card">
      <h3 class="panel-title">创建测试用例</h3>

      <el-row :gutter="16">
        <el-col :span="12">
          <div class="form-item">
            <label class="form-label">用例名称 <span class="required">*</span></label>
            <el-input v-model="caseName" placeholder="例如：登录后查询订单" clearable maxlength="100" />
          </div>
        </el-col>
        <el-col :span="12">
          <div class="form-item">
            <label class="form-label">所属目录 <span class="required">*</span></label>
            <el-select v-model="directoryId" placeholder="请选择目录" :disabled="!currentProjectId" class="full-width">
              <el-option v-for="directory in directories" :key="directory.id" :label="directory.name" :value="directory.id" />
              <template #footer>
                <el-button link type="primary" :loading="creatingDirectory" :disabled="!currentProjectId" @click="promptNewDirectory">
                  <el-icon><Plus /></el-icon>新增目录
                </el-button>
              </template>
            </el-select>
          </div>
        </el-col>
      </el-row>

      <div class="form-item">
        <label class="form-label">用例描述</label>
        <el-input v-model="caseDescription" type="textarea" :rows="2" placeholder="描述此用例的业务含义，如：验证登录后可以查询订单" clearable />
      </div>

      <!-- 执行环境 + 登录账户：账户默认取所选环境的默认账户，可随时切换；用例记住这里最终选择的账户 -->
      <div class="form-item">
        <label class="form-label">执行环境</label>
        <EnvironmentSelect v-model="caseEnvId" :project-id="currentProjectId" placeholder="不使用环境" />
        <span class="field-tip">脚本中的 ${xxx} 从所选环境取值；可在下拉末尾"环境配置"里新建</span>
      </div>

      <div class="form-item">
        <label class="form-label">登录账户</label>
        <el-select v-model="selectedLoginMethodId" placeholder="选择登录账户" class="full-width" :disabled="!currentProjectId" @change="onAccountChange">
          <el-option :value="NO_LOGIN_ACCOUNT" label="不用登录（直接打开目标网址）" />
          <el-option v-for="m in loginMethods" :key="m.id" :value="m.id" :label="`${typeLabel(m.type)} · ${m.username || m.name}`">
            <span>{{ typeLabel(m.type) }} · {{ m.username || m.name }}</span>
            <span v-if="currentEnv?.defaultLoginMethodId === m.id" class="account-tag is-default">环境默认</span>
            <span class="cache-tag" :class="m.cacheStatus === 'cached' ? 'is-cached' : 'is-uncached'">
              {{ m.cacheStatus === 'cached' ? '已缓存' : '未缓存' }}
            </span>
          </el-option>
          <el-option :value="NEW_LOGIN_ACCOUNT" label="新建登录账号…" />
        </el-select>
        <span v-if="currentEnv?.defaultLoginMethodId && followsEnvironmentDefault" class="field-tip">
          已带出该环境的默认登录账户，可随时切换
        </span>

        <div v-if="isNewLoginAccount(selectedLoginMethodId)" class="login-new-form">
          <div class="login-field-row">
            <span class="login-field-label">登录类型</span>
            <el-radio-group v-model="newLogin.type" class="login-field-input">
              <el-radio label="cas">CAS 登录</el-radio>
              <el-radio label="local">本地登录</el-radio>
            </el-radio-group>
          </div>
          <div class="login-field-row">
            <span class="login-field-label">登录网址</span>
            <PlaceholderInput v-model="newLogin.loginUrl" placeholder="例如：https://sso.example.com/login" class="login-field-input" :variables="variables" :resolution="resolution" :environment-name="environmentName" />
          </div>
          <div class="login-field-row">
            <span class="login-field-label">账号</span>
            <PlaceholderInput v-model="newLogin.username" placeholder="登录账号（可用 ${name} 引用参数）" class="login-field-input" :variables="variables" :resolution="resolution" :environment-name="environmentName" />
          </div>
          <div class="login-field-row">
            <span class="login-field-label">密码</span>
            <PlaceholderInput v-model="newLogin.password" placeholder="登录密码" show-password class="login-field-input" :resolution="resolution" :environment-name="environmentName" />
          </div>
          <div v-for="(step, si) in newLogin.extraSteps" :key="si" class="login-extra-step">
            <div class="login-field-row">
              <span class="login-field-label">动态值类型</span>
              <el-select v-model="step.valueType" placeholder="请选择动态值" class="login-field-input">
                <el-option v-for="opt in dynamicValueOptions" :key="opt" :label="opt" :value="opt" />
              </el-select>
            </div>
            <div v-if="step.valueType === '自定义'" class="login-field-row">
              <span class="login-field-label">自定义名称</span>
              <el-input v-model="step.customName" placeholder="请输入动态值名称" class="login-field-input" />
            </div>
            <div class="login-field-row">
              <span class="login-field-label">补充步骤</span>
              <el-input v-model="step.desc" placeholder="该动态值的处理步骤，如：识别图形验证码并填入" class="login-field-input" />
              <el-button type="danger" link @click="newLogin.extraSteps.splice(si, 1)">删除</el-button>
            </div>
          </div>
          <el-button type="primary" link @click="newLogin.extraSteps.push({ valueType: '', customName: '', desc: '' })">新增补充步骤</el-button>
          <div class="login-new-actions">
            <el-button type="primary" :loading="savingLogin" @click="saveNewLoginMethod">确认保存</el-button>
            <span class="field-tip">保存后自动选中（角色名默认为账号）</span>
          </div>
        </div>
      </div>

      <div v-if="needsTargetUrl(selectedLoginMethodId)" class="form-item">
        <label class="form-label">目标网址 <span class="required">*</span></label>
        <PlaceholderInput v-model="noneUrl" placeholder="例如：https://www.example.com（可用 ${baseUrl} 引用环境地址）" :variables="variables" :resolution="resolution" :environment-name="environmentName" />
      </div>

      <div class="form-item">
        <label class="form-label">测试指令（NLP） <span class="required">*</span></label>
        <PlaceholderEditor
          v-model="nlpInstruction"
          class="nlp-editor"
          :min-rows="5"
          placeholder="登录后的步骤，一行一个操作：输入xxx，点击xxx，验证xxx（登录步骤由登录账户自动处理，无需在此描述）"
          :variables="variables"
          :resolution="resolution"
          :environment-name="environmentName"
        />
      </div>

      <!-- AI 优化进行中：思考型模型需要 15~50 秒 -->
      <div v-if="optimizing" class="optimizing">
        <el-icon class="is-loading"><Loading /></el-icon>
        <span>AI 正在{{ optimizingMode === 'full' ? '优化步骤并识别参数' : '优化步骤' }}，已等待 {{ optimizeElapsed }} 秒</span>
        <span class="field-tip">通常需要 1~2 分钟，请勿离开页面</span>
      </div>

      <!-- 优化结果：结构化步骤气泡，可直接修改；NLP 文本由这里的步骤合成 -->
      <div v-if="stepsVisible" class="optimize-result">
        <div class="result-head">
          <span class="result-title">优化后的步骤</span>
          <span class="result-summary">{{ optimizeMeta?.summary || `${steps.length} 步` }}</span>
          <el-button link size="small" @click="undoOptimize">撤销优化</el-button>
        </div>
        <StepBubbles v-model="steps" />
        <div v-if="optimizeMeta?.appliedParameters?.length" class="result-note">
          <span class="note-label">已参数化</span>
          <el-tag v-for="name in optimizeMeta.appliedParameters" :key="name" size="small" type="primary" effect="plain">{{ name }}</el-tag>
        </div>
        <div v-if="optimizeMeta?.suggestions?.length" class="result-note is-warn">
          <span class="note-label">建议确认</span>
          <span>以下数据可能需要改成参数，如需请在步骤中手动写为 ${变量名}：{{ optimizeMeta.suggestions.join('；') }}</span>
        </div>
        <div v-if="optimizeMeta?.warnings?.length" class="result-note is-warn">
          <span class="note-label">提示</span>
          <span>{{ optimizeMeta.warnings.join('；') }}</span>
        </div>
        <div v-if="hasConfirmStep" class="result-note is-warn">
          <span class="note-label">待确认</span>
          <span>有 {{ confirmStepCount }} 步存在信息缺口，请核对后再创建</span>
        </div>
      </div>

      <div class="action-buttons">
        <el-button :disabled="!nlpInstruction.trim()" @click="previewVisible = true">替换预览</el-button>
        <el-button :loading="optimizing" :disabled="optimizing || !nlpInstruction.trim()" @click="handleOptimize">
          <el-icon><MagicStick /></el-icon>AI 优化
        </el-button>
        <el-button type="primary" :disabled="optimizing || !currentProjectId" @click="handleCreate">
          创建
        </el-button>
      </div>
    </div>

    <!-- 创建确认：先看优化后的步骤气泡，可修改，确认后才落库 -->
    <el-dialog v-model="confirmVisible" title="确认创建" width="720px" append-to-body :close-on-click-modal="false" class="confirm-dialog">
      <p class="confirm-hint">步骤已由 AI 优化，可继续修改；确认后将按下面的步骤创建用例。</p>
      <div class="confirm-meta">
        <span class="meta-item"><span class="meta-label">用例</span>{{ caseName.trim() }}</span>
        <span class="meta-item"><span class="meta-label">目录</span>{{ currentDirectoryName || '—' }}</span>
        <span class="meta-item"><span class="meta-label">环境</span>{{ currentEnv?.name || '不使用环境' }}</span>
        <span class="meta-item"><span class="meta-label">登录</span>{{ accountLabelForConfirm }}</span>
      </div>
      <StepBubbles v-model="steps" />
      <template #footer>
        <el-button @click="confirmVisible = false">返回修改</el-button>
        <el-button type="primary" :loading="creating" @click="confirmCreate">确认创建</el-button>
      </template>
    </el-dialog>

    <!-- 替换预览：按当前环境解析结果展示占位符替换后的内容 -->
    <el-dialog v-model="previewVisible" title="替换预览" width="720px" append-to-body>
      <div class="preview-dialog">
        <ResolvedPreview v-if="needsTargetUrl(selectedLoginMethodId)" :text="noneUrl" :resolution="resolution" title="目标网址" />
        <ResolvedPreview :text="nlpInstruction" :resolution="resolution" title="测试指令（NLP）" />
        <el-empty v-if="!previewHasPlaceholder" description="当前内容没有占位符（如 ${name}），无需替换" :image-size="60" />
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { MagicStick, Plus, Loading } from '@element-plus/icons-vue'
import { PlaceholderInput, ResolvedPreview, StepBubbles } from '@/components/common'
import { PlaceholderEditor } from '@/components/code'
import { usePlaceholderResolution } from '@/composables/usePlaceholderResolution'
import { usePlaceholderSuggestions } from '@/composables/usePlaceholderSuggestions'
import { placeholderNames as placeholderNamesOf, isTestUrlAcceptable } from '@/utils/placeholder'
import { useProjectStore, useCaseStore } from '@/stores'
import EnvironmentSelect from '@/components/env/EnvironmentSelect.vue'
import {
  createCaseDirectory, getCaseDirectories, getLoginMethods, createLoginMethod,
  type CaseDirectory, type LoginMethod, type LoginMethodType,
} from '@/api/cases'
import { optimizeNlp, type NlpOptimizeMode, type NlpOptimizeResult } from '@/api/nlp'
import { resultToSteps, stepsToNlp, type BubbleStep } from '@/utils/stepBubbles'
import {
  NO_LOGIN_ACCOUNT, NEW_LOGIN_ACCOUNT,
  isNoLoginAccount, isNewLoginAccount, needsTargetUrl,
} from '@/utils/loginAccount'

const projectStore = useProjectStore()
const caseStore = useCaseStore()

const currentProjectId = computed(() => projectStore.currentProject?.id || '')

// ── 所属目录（下拉末尾可直接新增） ──
const directoryId = ref('')
const directories = ref<CaseDirectory[]>([])
const creatingDirectory = ref(false)
const currentDirectoryName = computed(() => directories.value.find(d => d.id === directoryId.value)?.name || '')

const loadDirectories = async (pid: string) => {
  directories.value = pid ? await getCaseDirectories(pid) : []
}

const promptNewDirectory = async () => {
  if (!currentProjectId.value) return
  try {
    const { value } = await ElMessageBox.prompt('目录名称', '新增目录', {
      confirmButtonText: '创建',
      cancelButtonText: '取消',
      inputPattern: /\S+/,
      inputErrorMessage: '请输入目录名称',
    })
    creatingDirectory.value = true
    const created = await createCaseDirectory({ projectId: currentProjectId.value, name: value.trim() })
    await loadDirectories(currentProjectId.value)
    directoryId.value = created.id
    ElMessage.success('目录已创建')
  } catch (e: any) {
    if (e !== 'cancel' && e !== 'close') {
      ElMessage.error(e?.response?.data?.error || e?.message || '创建目录失败')
    }
  } finally {
    creatingDirectory.value = false
  }
}

// ── 执行环境 + 登录账户 ──
/** 用例自己的执行环境（随用例保存到 test_cases.environment_id）；null = 不使用环境 */
const caseEnvId = ref<string | null>(null)
const currentEnv = computed(() => projectStore.environments.find(e => e.id === caseEnvId.value) || null)

const loginMethods = ref<LoginMethod[]>([])
const selectedLoginMethodId = ref(NO_LOGIN_ACCOUNT)
const noneUrl = ref('')
/** 用户手动选过账户后不再跟随环境默认账户 */
const accountTouched = ref(false)
const followsEnvironmentDefault = computed(() =>
  !accountTouched.value && !!currentEnv.value?.defaultLoginMethodId && selectedLoginMethodId.value === currentEnv.value.defaultLoginMethodId)

/** 把账户切到所选环境的默认账户；环境没有默认账户（或账户已不属于该项目）时回落为"不用登录" */
const applyEnvironmentDefaultAccount = () => {
  const id = currentEnv.value?.defaultLoginMethodId || ''
  selectedLoginMethodId.value = id && loginMethods.value.some(m => m.id === id) ? id : NO_LOGIN_ACCOUNT
}

watch([currentEnv, loginMethods], () => {
  if (!accountTouched.value) applyEnvironmentDefaultAccount()
})

// 选"新建登录账号…"不算做出选择；选"不用登录"或具体账户都算
const onAccountChange = () => {
  if (!isNewLoginAccount(selectedLoginMethodId.value)) accountTouched.value = true
}

const typeLabel = (type?: LoginMethodType) => (type === 'cas' ? 'CAS' : type === 'local' ? '本地' : '免登录')

const accountLabelForConfirm = computed(() => {
  if (isNewLoginAccount(selectedLoginMethodId.value)) return '新建的登录账号'
  const m = loginMethods.value.find(x => x.id === selectedLoginMethodId.value)
  return m ? `${typeLabel(m.type)} · ${m.username || m.name}` : '不用登录'
})

// ── 新建登录账号（并入了登录账户下拉） ──
interface ExtraStep { valueType: string; customName: string; desc: string }
const dynamicValueOptions = ['图形验证码', '短信验证码', '滑块验证', '邮件验证码', '自定义']
const emptyNewLogin = () => ({ type: 'cas' as LoginMethodType, loginUrl: '', username: '', password: '', extraSteps: [] as ExtraStep[] })
const newLogin = ref(emptyNewLogin())

// 补充步骤（结构化）→ stepsNlp 存储文本（[动态] 前缀，与执行引擎兼容）
const extraStepsToNlp = (steps: ExtraStep[]): string => {
  return steps.filter(s => s.desc.trim()).map(s => `[动态] ${s.desc.trim()}`).join('\n')
}

const savingLogin = ref(false)

const validateNewLogin = (): string | null => {
  const f = newLogin.value
  if (!f.loginUrl.trim()) return '请输入登录网址'
  if (!f.username.trim() || !f.password.trim()) return '请输入账号和密码'
  for (const s of f.extraSteps) {
    if (!s.valueType) return '请选择补充步骤的动态值类型'
    if (s.valueType === '自定义' && !s.customName.trim()) return '请输入自定义动态值名称'
    if (!s.desc.trim()) return '请填写补充步骤内容'
  }
  return null
}

// 确认保存新建登录账号（账号即角色名，点击即落库并自动选中）
const saveNewLoginMethod = async (): Promise<LoginMethod | null> => {
  const err = validateNewLogin()
  if (err) { ElMessage.warning(err); return null }
  if (!currentProjectId.value) return null
  savingLogin.value = true
  try {
    const f = newLogin.value
    const created = await createLoginMethod({
      projectId: currentProjectId.value,
      type: f.type,
      name: `${f.type}登录-${f.username.trim()}`,
      roleName: f.username.trim(),
      loginUrl: f.loginUrl.trim(),
      username: f.username.trim(),
      password: f.password,
      stepsNlp: extraStepsToNlp(f.extraSteps) || undefined,
    })
    loginMethods.value = await getLoginMethods(currentProjectId.value)
    selectedLoginMethodId.value = created.id
    accountTouched.value = true
    newLogin.value = emptyNewLogin()
    ElMessage.success('登录账号已保存')
    return created
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.error || e?.message || '保存登录账号失败')
    return null
  } finally {
    savingLogin.value = false
  }
}

/**
 * 落库前确认登录账户：新建未保存 → 自动保存；不用登录 → 必须有合法目标网址，返回 ''；已选 → 原 id。
 * 返回 null 表示校验未通过。
 */
/** 不用登录时的目标网址校验，通过返回 true 并给出提示；返回 '' 表示不用登录 */
const validateNoneUrl = (): boolean => {
  const url = noneUrl.value.trim()
  if (!url) { ElMessage.warning('请输入目标网址，或选择登录账户'); return false }
  if (!isTestUrlAcceptable(url)) {
    ElMessage.warning('目标网址需以 http:// 或 https:// 开头，或以占位符开头（如 ${baseUrl}/order）')
    return false
  }
  return true
}

const resolveAccountId = async (): Promise<string | null> => {
  if (isNewLoginAccount(selectedLoginMethodId.value)) {
    const created = await saveNewLoginMethod()
    return created ? created.id : null
  }
  if (isNoLoginAccount(selectedLoginMethodId.value)) return validateNoneUrl() ? '' : null
  return selectedLoginMethodId.value
}

// ── 用例基本信息 ──
const caseName = ref('')
const caseDescription = ref('')
const nlpInstruction = ref('')

// ── 占位符解析与补全 ──
/** 参与占位符扫描的文本：NLP、目标网址、内联新建登录方式的字段 */
const placeholderTexts = computed(() => [
  nlpInstruction.value, noneUrl.value,
  newLogin.value.loginUrl, newLogin.value.username, newLogin.value.password,
])
const { resolution, environmentName } = usePlaceholderResolution(
  currentProjectId,
  placeholderTexts,
  computed(() => caseEnvId.value),
)
const { variables } = usePlaceholderSuggestions(currentProjectId, caseEnvId)

// ── AI 优化：统一 NLP 优化服务，结果以步骤气泡展示并可修改 ──
const steps = ref<BubbleStep[]>([])
/** 气泡显示期间，NLP 文本由气泡合成；用户直接改 NLP 文本则气泡失效 */
const stepsVisible = ref(false)
const optimizeMeta = ref<Pick<NlpOptimizeResult, 'appliedParameters' | 'suggestions' | 'warnings' | 'summary'> | null>(null)
const nlpBeforeOptimize = ref('')
const optimizing = ref(false)
const optimizingMode = ref<NlpOptimizeMode>('rewrite')
const optimizeElapsed = ref(0)
let elapsedTimer: number | null = null

const confirmStepCount = computed(() => steps.value.filter(s => s.status === 'needs_confirmation' || s.status === 'manual_review').length)
const hasConfirmStep = computed(() => confirmStepCount.value > 0)

let syncingFromSteps = false
watch(steps, next => {
  if (!stepsVisible.value) return
  syncingFromSteps = true
  nlpInstruction.value = stepsToNlp(next)
  syncingFromSteps = false
}, { deep: true })

watch(nlpInstruction, text => {
  if (syncingFromSteps || !stepsVisible.value) return
  if (text !== stepsToNlp(steps.value)) {
    // 用户直接改了 NLP 文本：气泡不再与文本对应，收起优化结果
    stepsVisible.value = false
    steps.value = []
    optimizeMeta.value = null
  }
})

const stopElapsedTimer = () => {
  if (elapsedTimer !== null) { window.clearInterval(elapsedTimer); elapsedTimer = null }
}

/** 调统一 NLP 优化服务并把结果放进气泡；失败时提示并返回 false（不拿未优化内容继续） */
const runOptimize = async (mode: NlpOptimizeMode): Promise<boolean> => {
  const nlp = nlpInstruction.value.trim()
  if (!nlp) { ElMessage.warning('请输入测试指令（NLP）'); return false }
  optimizing.value = true
  optimizingMode.value = mode
  optimizeElapsed.value = 0
  stopElapsedTimer()
  elapsedTimer = window.setInterval(() => { optimizeElapsed.value += 1 }, 1000)
  try {
    const result = await optimizeNlp({
      nlp,
      projectId: currentProjectId.value || null,
      environmentId: caseEnvId.value || null,
      mode,
    })
    if (!stepsVisible.value) nlpBeforeOptimize.value = nlp
    steps.value = resultToSteps(result)
    optimizeMeta.value = {
      appliedParameters: result.appliedParameters || [],
      suggestions: result.suggestions || [],
      warnings: result.warnings || [],
      summary: result.summary || '',
    }
    stepsVisible.value = true
    return true
  } catch (e: any) {
    const timedOut = e?.code === 'ECONNABORTED' || /timeout/i.test(e?.message || '')
    ElMessage.error(timedOut ? 'AI 优化超时，请稍后重试' : (e?.response?.data?.error || e?.message || 'AI 优化失败'))
    return false
  } finally {
    stopElapsedTimer()
    optimizing.value = false
  }
}

/** AI 优化入口：步骤优化 + 参数化（full） */
const handleOptimize = async () => {
  await runOptimize('full')
}

const undoOptimize = () => {
  stepsVisible.value = false
  steps.value = []
  optimizeMeta.value = null
  if (nlpBeforeOptimize.value) {
    syncingFromSteps = true
    nlpInstruction.value = nlpBeforeOptimize.value
    syncingFromSteps = false
  }
}

// ── 创建：先展示优化后的步骤气泡，确认后落库 ──
const confirmVisible = ref(false)
const creating = ref(false)

const handleCreate = async () => {
  if (!currentProjectId.value) { ElMessage.warning('请先在右上角选择项目'); return }
  if (!caseName.value.trim()) { ElMessage.warning('请输入用例名称'); return }
  if (!directoryId.value) { ElMessage.warning('请选择所属目录'); return }
  if (!nlpInstruction.value.trim()) { ElMessage.warning('请输入测试指令（NLP）'); return }
  // 账户 / 目标网址的问题先拦住，不让用户白等一轮 AI 优化
  if (needsTargetUrl(selectedLoginMethodId.value) && !validateNoneUrl()) return
  const newLoginError = isNewLoginAccount(selectedLoginMethodId.value) ? validateNewLogin() : null
  if (newLoginError) { ElMessage.warning(newLoginError); return }

  // 气泡里已经是优化服务产出的步骤（可能被用户改过）时不再重复调用；否则先做一次步骤优化（rewrite）
  if (!stepsVisible.value) {
    const ok = await runOptimize('rewrite')
    if (!ok) return
  }
  if (!stepsToNlp(steps.value).trim()) {
    ElMessage.warning('优化后没有可执行的步骤，请补充测试指令')
    return
  }
  confirmVisible.value = true
}

const confirmCreate = async () => {
  const projectId = currentProjectId.value
  if (!projectId || !directoryId.value) { ElMessage.warning('请先选择项目与所属目录'); return }
  const loginMethodId = await resolveAccountId()
  if (loginMethodId === null) return

  creating.value = true
  try {
    const created = await caseStore.addCase({
      projectId,
      directoryId: directoryId.value,
      loginMethodId: loginMethodId || undefined,
      name: caseName.value.trim(),
      description: caseDescription.value.trim() || undefined,
      // 优化后的步骤，一步一行；带标记让后端不再二次标准化
      nlp: stepsToNlp(steps.value),
      environmentId: caseEnvId.value || undefined,
      url: loginMethodId ? undefined : noneUrl.value.trim(),
      executionMode: 'NLP',
      nlpOptimized: true,
    })
    if (!created) throw new Error('创建测试用例失败')
    ElMessage.success('测试用例创建成功')
    confirmVisible.value = false
    handleClear()
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.error || error?.message || '创建测试用例失败')
  } finally {
    creating.value = false
  }
}

// ── 替换预览 ──
const previewVisible = ref(false)
/** 弹窗只展示目标网址与 NLP，所以只看这两处有没有占位符（内联新建账号表单里的不算） */
const previewHasPlaceholder = computed(() => placeholderNamesOf(
  needsTargetUrl(selectedLoginMethodId.value) ? [noneUrl.value, nlpInstruction.value] : [nlpInstruction.value],
).length > 0)

// ── 生命周期 ──
watch(currentProjectId, async id => {
  directoryId.value = ''
  caseEnvId.value = null
  accountTouched.value = false
  selectedLoginMethodId.value = NO_LOGIN_ACCOUNT
  await loadDirectories(id)
  loginMethods.value = id ? await getLoginMethods(id) : []
}, { immediate: true })

const handleClear = () => {
  caseName.value = ''
  caseDescription.value = ''
  nlpInstruction.value = ''
  noneUrl.value = ''
  stepsVisible.value = false
  steps.value = []
  optimizeMeta.value = null
  nlpBeforeOptimize.value = ''
}
</script>

<style lang="scss" scoped>
.create-view {
  display: flex;
  justify-content: center;
}

.create-card {
  width: 100%;
  max-width: 880px;
  background: var(--color-bg-card);
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-large);
  box-shadow: var(--shadow-light);
  padding: 28px 32px 24px;

  .panel-title {
    margin: 0 0 24px;
    font-size: 18px;
    font-weight: 600;
    line-height: 1.4;
    color: var(--color-text-primary);
  }

  .form-item {
    margin-bottom: 20px;

    .form-label {
      display: block;
      margin-bottom: 8px;
      font-size: 14px;
      font-weight: 500;
      color: var(--color-text-regular);
    }

    .required { color: var(--el-color-danger); margin-left: 2px; }
  }

  .full-width { width: 100%; }

  .field-tip {
    display: block;
    margin-top: 6px;
    font-size: 12px;
    line-height: 1.6;
    color: var(--color-text-secondary);
  }

  .nlp-editor { width: 100%; }

  .optimizing {
    display: flex;
    align-items: center;
    gap: 8px;
    margin: -4px 0 16px;
    padding: 12px 14px;
    border-radius: var(--border-radius-base);
    background: var(--el-color-primary-light-9);
    color: var(--color-text-regular);
    font-size: 14px;

    .el-icon { color: var(--color-primary); }
    .field-tip { margin: 0; }
  }

  .optimize-result {
    margin-bottom: 20px;
    padding: 14px 16px;
    border: 1px solid var(--color-border-lighter);
    border-radius: var(--border-radius-large);
    background: var(--color-bg-page);
  }

  .result-head {
    display: flex;
    align-items: center;
    gap: 10px;
    margin-bottom: 10px;

    .result-title { font-size: 14px; font-weight: 600; color: var(--color-text-primary); }
    .result-summary { font-size: 12px; color: var(--color-text-secondary); }
    .el-button { margin-left: auto; }
  }

  .result-note {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 6px;
    margin-top: 10px;
    font-size: 12px;
    line-height: 1.6;
    color: var(--color-text-regular);

    &.is-warn { color: var(--el-color-warning-dark-2); }

    .note-label {
      flex: none;
      font-weight: 500;
      padding: 0 6px;
      border-radius: var(--border-radius-small);
      background: var(--el-fill-color);
      color: var(--color-text-secondary);
    }

    &.is-warn .note-label { background: var(--el-color-warning-light-9); }
  }

  .action-buttons {
    display: flex;
    justify-content: flex-end;
    gap: 12px;
    padding-top: 4px;

    .el-button + .el-button { margin-left: 0; }
  }
}

.account-tag,
.cache-tag {
  float: right;
  margin-left: 8px;
  font-size: 12px;
  line-height: 18px;
  padding: 0 6px;
  border-radius: 999px;
}

.account-tag.is-default { color: var(--color-primary); background: var(--el-color-primary-light-9); }
.cache-tag {
  &.is-cached { color: var(--el-color-success-dark-2); background: var(--el-color-success-light-9); }
  &.is-uncached { color: var(--el-color-warning-dark-2); background: var(--el-color-warning-light-9); }
}

.login-new-form {
  margin-top: 12px;
  padding: 16px;
  border: 1px solid var(--color-border-lighter);
  border-radius: var(--border-radius-base);
  background: var(--color-bg-page);
  display: flex;
  flex-direction: column;
  gap: 10px;

  .login-field-row {
    display: flex;
    align-items: center;
    gap: 10px;

    .login-field-label { flex: 0 0 80px; font-size: 13px; color: var(--color-text-regular); text-align: right; }
    .login-field-input { flex: 1; }
  }

  .login-extra-step {
    padding: 10px 10px 10px 90px;
    border: 1px dashed var(--color-border-base);
    border-radius: var(--border-radius-base);
    display: flex;
    flex-direction: column;
    gap: 8px;
  }

  .login-new-actions {
    display: flex;
    align-items: center;
    gap: 10px;
  }

  > .el-button { align-self: flex-start; }
}

.confirm-dialog {
  .confirm-hint {
    margin: 0 0 12px;
    font-size: 13px;
    color: var(--color-text-secondary);
  }

  .confirm-meta {
    display: flex;
    flex-wrap: wrap;
    gap: 8px 16px;
    margin-bottom: 14px;
    font-size: 13px;
    color: var(--color-text-regular);

    .meta-label {
      margin-right: 6px;
      padding: 0 6px;
      border-radius: var(--border-radius-small);
      background: var(--el-fill-color);
      color: var(--color-text-secondary);
    }
  }
}

.preview-dialog {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
</style>
