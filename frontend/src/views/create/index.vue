<template>
  <div class="create-view">
    <div class="create-card">
      <h3 class="panel-title">创建测试用例</h3>

      <el-row :gutter="16">
        <el-col :span="8">
          <div class="form-item">
            <label class="form-label">用例名称 <span class="required">*</span></label>
            <el-input v-model="caseName" placeholder="例如：登录后查询订单" clearable maxlength="100" />
          </div>
        </el-col>
        <el-col :span="8">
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
        <el-col :span="8">
          <!-- 执行环境：与用例名称、目录同行；脚本中的占位符从所选环境取值 -->
          <div class="form-item">
            <label class="form-label">
              执行环境
              <el-tooltip content="脚本中的 ${xxx} 从所选环境取值；可在下拉末尾“环境配置”里新建" placement="top">
                <el-icon class="tip-icon"><QuestionFilled /></el-icon>
              </el-tooltip>
            </label>
            <EnvironmentSelect v-model="caseEnvId" :project-id="currentProjectId" placeholder="不使用环境" />
          </div>
        </el-col>
      </el-row>

      <div class="form-item">
        <label class="form-label">用例描述</label>
        <el-input v-model="caseDescription" type="textarea" :rows="2" placeholder="描述此用例的业务含义，如：验证登录后可以查询订单" clearable />
      </div>

      <!-- 登录账户：账户默认取所选环境的默认账户，可随时切换；用例记住这里最终选择的账户 -->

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

        <el-collapse-transition>
        <!-- 新建登录账号：选了执行环境时登录网址默认取环境地址；保存后环境还没有默认账户的话把它设为默认 -->
        <NewAccountForm
          v-if="isNewLoginAccount(selectedLoginMethodId)"
          v-model="newLogin"
          class="login-new-form"
          show-save
          :saving="savingLogin"
          :default-login-url="currentEnv?.baseUrl"
          :variables="envVariables"
          :resolution="resolution"
          :environment-name="environmentName"
          @save="saveNewLoginMethod"
        />
        </el-collapse-transition>
      </div>

      <el-collapse-transition>
      <div v-if="showEntryUrl(selectedLoginMethodId, caseEnvId)" class="form-item collapse-item">
        <label class="form-label">目标网址 <span class="required">*</span></label>
        <PlaceholderInput v-model="noneUrl" placeholder="例如：https://www.example.com（可用 ${baseUrl} 引用环境地址）" :variables="variables" :resolution="resolution" :environment-name="environmentName" />
      </div>
      </el-collapse-transition>

      <!-- 用例变量：只在本用例生效，与环境变量同构（列表 / JSON / 导入 / 导出）；修改留在草稿，随用例一起保存 -->
      <div class="form-item">
        <div class="vars-head">
          <el-button link type="primary" @click="varsVisible = !varsVisible">
            <el-icon :class="{ 'is-open': varsVisible }"><ArrowRight /></el-icon>
            用例变量<span v-if="caseVarCount" class="vars-count">{{ caseVarCount }}</span>
          </el-button>
          <span class="field-tip">测试指令里用 ${{ '{case.路径}' }} 引用；环境变量写 ${{ '{env.路径}' }}</span>
        </div>
        <el-collapse-transition>
          <CaseVariablesEditor v-if="varsVisible" v-model="caseVariablesDraft" v-model:sources="caseVariableSourcesDraft" />
        </el-collapse-transition>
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
      <transition name="fade">
        <div v-if="optimizing" class="optimizing">
          <el-icon class="is-loading"><Loading /></el-icon>
          <span>AI 正在{{ optimizingMode === 'full' ? '优化步骤并识别参数' : '优化步骤' }}，已等待 {{ optimizeElapsed }} 秒</span>
          <span class="field-tip">通常需要 1~2 分钟，请勿离开页面</span>
        </div>
      </transition>

      <!-- 优化结果：结构化步骤气泡，可直接修改；NLP 文本由这里的步骤合成 -->
      <el-collapse-transition>
      <div v-if="stepsVisible" class="optimize-result">
        <div class="result-head">
          <span class="result-title">优化后的步骤</span>
          <span class="result-summary">{{ optimizeMeta?.summary || `${steps.length} 步` }}</span>
          <el-button link size="small" @click="undoOptimize">撤销优化</el-button>
        </div>
        <StepBubbles v-model="steps" :picker="pick.picker" />
        <OptimizeNotes ref="optimizeNotesRef" :result="optimizeMeta" :steps="steps" :guessed="pick.guessedNames.value" :env-available="!!caseEnvId" @add-parameter="addNewParameter" />
      </div>
      </el-collapse-transition>

      <div class="action-buttons">
        <el-button :disabled="!nlpInstruction.trim()" @click="previewVisible = true">替换预览</el-button>
        <el-button :disabled="!nlpInstruction.trim()" @click="openParameterize">
          <el-icon><Operation /></el-icon>智能参数化
        </el-button>
        <el-button :disabled="optimizing || !nlpInstruction.trim()" @click="handleOptimize">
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
      <StepBubbles v-model="steps" :picker="pick.picker" />
      <template #footer>
        <el-button @click="confirmVisible = false">返回修改</el-button>
        <el-button type="primary" :loading="creating" @click="confirmCreate">确认创建</el-button>
      </template>
    </el-dialog>

    <!-- 智能参数化三栏工作台：左栏 AI 解析（手动触发）、中栏候选勾选、右栏替换后预览；采纳后只写回描述草稿 -->
    <NlpParameterizeWorkbench
      v-model="parameterizeVisible"
      :nlp="nlpInstruction"
      :project-id="currentProjectId"
      :environment-id="caseEnvId"
      :environment-name="currentEnv?.name"
      :case-variables="caseVariablesDraft"
      source="create"
      @update:environment-id="caseEnvId = $event"
      @adopt="onParameterizeAdopt"
    />

    <!-- AI 优化三栏工作台：左栏思考过程、中栏变量替换候选、右栏优化后步骤；应用后只写回描述草稿 -->
    <NlpOptimizeWorkbench
      v-model="optimizeVisible"
      :nlp="nlpInstruction"
      :project-id="currentProjectId"
      :environment-id="caseEnvId"
      :environment-name="currentEnv?.name"
      :case-variables="caseVariablesDraft"
      source="create"
      @update:environment-id="caseEnvId = $event"
      @apply="onWorkbenchApply"
      @discard="onWorkbenchDiscard"
    />

    <!-- 替换预览：按当前环境解析结果展示占位符替换后的内容 -->
    <el-dialog v-model="previewVisible" title="替换预览" width="720px" append-to-body>
      <div class="preview-dialog">
        <ResolvedPreview v-if="showEntryUrl(selectedLoginMethodId, caseEnvId)" :text="noneUrl" :resolution="resolution" title="目标网址" />
        <ResolvedPreview :text="nlpInstruction" :resolution="resolution" title="测试指令（NLP）" />
        <el-empty v-if="!previewHasPlaceholder" description="当前内容没有占位符（如 ${name}），无需替换" :image-size="60" />
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowRight, MagicStick, Operation, Plus, Loading, QuestionFilled } from '@element-plus/icons-vue'
import { PlaceholderInput, ResolvedPreview, StepBubbles, OptimizeNotes, NewAccountForm, NlpOptimizeWorkbench, NlpParameterizeWorkbench } from '@/components/common'
import CaseVariablesEditor from '@/components/common/CaseVariablesEditor.vue'
import { PlaceholderEditor } from '@/components/code'
import { usePlaceholderResolution } from '@/composables/usePlaceholderResolution'
import { usePlaceholderSuggestions } from '@/composables/usePlaceholderSuggestions'
import {
  caseVariablesTree, environmentTree, isTestUrlAcceptable, placeholderNames as placeholderNamesOf,
  replaceLiteralWithPlaceholder,
} from '@/utils/placeholder'
import { countLeaves } from '@/utils/variableTree'
import { useProjectStore, useCaseStore } from '@/stores'
import EnvironmentSelect from '@/components/env/EnvironmentSelect.vue'
import { updateEnvironment, addEnvironmentVariable } from '@/api'
import type { Environment } from '@/types'
import {
  createCaseDirectory, getCaseDirectories, getLoginMethods, createLoginMethod,
  type CaseDirectory, type LoginMethod, type LoginMethodType,
} from '@/api/cases'
import { optimizeNlp, reportOptimizeAdoption, type NlpOptimizeMode, type NlpOptimizeNewParameter, type NlpOptimizeResult } from '@/api/nlp'
import { confirmSteps, resultToSteps, stepsToNlp, type BubbleStep } from '@/utils/stepBubbles'
import { useParameterCandidates } from '@/composables/useParameterCandidates'
import { saveCaseSteps, stepsFromText } from '@/utils/caseStepsStorage'
import {
  NO_LOGIN_ACCOUNT, NEW_LOGIN_ACCOUNT,
  isNoLoginAccount, isNewLoginAccount,
} from '@/utils/loginAccount'
import { showEntryUrl } from '@/utils/caseEntryUrl'
import { emptyNewAccountForm, validateNewAccount, toCreatePayload, type NewAccountFormData } from '@/utils/newLoginAccount'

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

// ── 新建登录账号（并入了登录账户下拉；表单为公共组件 NewAccountForm） ──
const newLogin = ref<NewAccountFormData>(emptyNewAccountForm())

const savingLogin = ref(false)

/**
 * 已选执行环境且该环境还没有默认账户时，把新建的账户设为它的默认账户
 * （账户是项目级资产，"写进环境"即环境的默认账户引用；环境已有默认账户时不覆盖，避免影响其它用例）。
 */
const attachAccountToEnvironment = async (account: LoginMethod) => {
  const env = currentEnv.value
  if (!env || (env.defaultLoginMethodId && loginMethods.value.some(m => m.id === env.defaultLoginMethodId))) return
  try {
    await updateEnvironment(env.id, {
      projectId: env.projectId || currentProjectId.value,
      name: env.name,
      baseUrl: env.baseUrl,
      defaultLoginMethodId: account.id,
    } as Partial<Environment>)
    await projectStore.fetchEnvironments(currentProjectId.value)
    ElMessage.success(`已把该账户设为环境「${env.name}」的默认登录账户`)
  } catch (e: any) {
    ElMessage.warning(e?.response?.data?.error || e?.message || '账户已保存，但设为环境默认账户失败')
  }
}

// 确认保存新建登录账号（账号即角色名，点击即落库并自动选中）
const saveNewLoginMethod = async (): Promise<LoginMethod | null> => {
  const err = validateNewAccount(newLogin.value, currentEnv.value?.baseUrl)
  if (err) { ElMessage.warning(err); return null }
  if (!currentProjectId.value) return null
  savingLogin.value = true
  try {
    const created = await createLoginMethod(toCreatePayload(newLogin.value, currentProjectId.value, currentEnv.value?.baseUrl))
    loginMethods.value = await getLoginMethods(currentProjectId.value)
    selectedLoginMethodId.value = created.id
    accountTouched.value = true
    newLogin.value = emptyNewAccountForm()
    ElMessage.success('登录账号已保存')
    await attachAccountToEnvironment(created)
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
  if (!url) { ElMessage.warning('请输入目标网址，或选择登录账户 / 执行环境'); return false }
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
  if (isNoLoginAccount(selectedLoginMethodId.value)) return showEntryUrl(selectedLoginMethodId.value, caseEnvId.value) && !validateNoneUrl() ? null : ''
  return selectedLoginMethodId.value
}

// ── 用例基本信息 ──
const caseName = ref('')
const caseDescription = ref('')
const nlpInstruction = ref('')
/** 用例变量草稿（JSON 字符串）：新用例还没有 ID，变量留在页面，随用例创建一并提交 */
const caseVariablesDraft = ref<string | null>(null)
const caseVariableSourcesDraft = ref<string | null>(null)
const varsVisible = ref(false)
const caseVarCount = computed(() => countLeaves(caseVariablesTree(caseVariablesDraft.value)))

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
  { caseVariables: caseVariablesDraft },
)
/** 变量树：用例上下文 → 带来源的虚拟树（用例变量 + 环境变量）；envVariables 是纯环境变量树，给只能引用环境变量的登录方式字段 */
const { variables, envVariables, environment } = usePlaceholderSuggestions(currentProjectId, caseEnvId, caseVariablesDraft)
/** 解析用例变量来源表（变量名 → manual / import）；只用于展示 */
const parseCaseVariableSources = (json: string | null | undefined): Record<string, 'manual' | 'import'> => {
  try {
    const parsed = JSON.parse(json || '{}') as Record<string, unknown>
    return parsed && typeof parsed === 'object' ? (parsed as Record<string, 'manual' | 'import'>) : {}
  } catch {
    return {}
  }
}

// ── AI 优化：统一 NLP 优化服务，结果以步骤气泡展示并可修改 ──
const steps = ref<BubbleStep[]>([])
/** 推测参数的候选：最可能的结果已直接替换并标为待确认，点击可换成其它候选或自定义 */
const pick = useParameterCandidates(steps)
/** 气泡显示期间，NLP 文本由气泡合成；用户直接改 NLP 文本则气泡失效 */
const stepsVisible = ref(false)
/** 当前这批气泡对应的优化记录：创建成功后上报"已应用"，撤销 / 被新结果替换时上报"放弃"（统计采纳率） */
let pendingOptimizeId: string | null = null
const optimizeMeta = ref<Pick<NlpOptimizeResult, 'appliedParameters' | 'guessedParameters' | 'suggestions' | 'warnings' | 'summary' | 'newParameters'> | null>(null)
const optimizeNotesRef = ref<InstanceType<typeof OptimizeNotes> | null>(null)

/**
 * AI 建议的新变量：写入所选执行环境，并把步骤里的该取值改成 ${变量名}。
 * 只在已选择执行环境时可用（变量必须有地方存放）。
 */
const addNewParameter = async (item: NlpOptimizeNewParameter, target: 'case' | 'env' = 'case') => {
  const fail = (message: string) => {
    ElMessage.warning(message)
    optimizeNotesRef.value?.resetParameterAdding(item.text)
  }
  // 新变量会成为某个来源的顶层变量：不能与用例变量、环境变量的顶层名重复，也不能是保留名
  const taken = new Set<string>([
    ...Object.keys(caseVariablesTree(caseVariablesDraft.value)),
    ...Object.keys(environmentTree(environment.value)),
  ])
  if (taken.has(item.name) || item.name === 'case' || item.name === 'env') {
    fail(`变量名「${item.name}」已存在或是保留名，请换一个名字`)
    return
  }
  const placeholder = `${target}.${item.name}`
  if (target === 'case') {
    // 加到用例变量：只改页面草稿，随用例保存后生效
    const tree = caseVariablesTree(caseVariablesDraft.value)
    tree[item.name] = item.text
    caseVariablesDraft.value = JSON.stringify(tree)
    const sources = parseCaseVariableSources(caseVariableSourcesDraft.value)
    sources[item.name] = 'manual'
    caseVariableSourcesDraft.value = JSON.stringify(sources)
  } else {
    if (!caseEnvId.value) { fail('请先选择执行环境，再加入参数'); return }
    try {
      await addEnvironmentVariable(caseEnvId.value, item.name, item.text)
    } catch (e: any) {
      ElMessage.error(e?.response?.data?.error || e?.message || '加入执行环境失败')
      optimizeNotesRef.value?.resetParameterAdding(item.text)
      return
    }
    try { await projectStore.fetchEnvironments(currentProjectId.value) } catch { /* 环境列表刷新失败不影响已写入的变量 */ }
  }
  let replaced = 0
  steps.value = steps.value.map((s) => {
    const next = replaceLiteralWithPlaceholder(s.instruction, item.text, placeholder)
    if (next === s.instruction) return s
    replaced++
    return { ...s, instruction: next }
  })
  optimizeNotesRef.value?.markParameterAdded(item.text)
  const where = target === 'case' ? '用例变量' : '执行环境'
  ElMessage.success(replaced
    ? `已把「${item.name}」加入${where}，并把 ${replaced} 个步骤里的取值改为 \${${placeholder}}`
    : `已把「${item.name}」加入${where}；步骤里没有找到可替换的取值`)
}
const nlpBeforeOptimize = ref('')
const optimizing = ref(false)
const optimizingMode = ref<NlpOptimizeMode>('rewrite')
const optimizeElapsed = ref(0)
let elapsedTimer: number | null = null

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
    pick.reset(null)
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
      source: 'create',
    })
    // 上一批气泡还没创建就被新结果替换：按放弃上报
    void reportOptimizeAdoption(pendingOptimizeId, { action: 'discard' })
    pendingOptimizeId = result.optimizeId ?? null
    if (!stepsVisible.value) nlpBeforeOptimize.value = nlp
    steps.value = resultToSteps(result)
    pick.reset(result.candidates)
    optimizeMeta.value = {
      appliedParameters: result.appliedParameters || [],
      guessedParameters: result.guessedParameters || [],
      suggestions: result.suggestions || [],
      warnings: result.warnings || [],
      summary: result.summary || '',
      newParameters: result.newParameters || [],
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

/**
 * AI 优化入口：打开三栏工作台（流式思考过程 + 变量替换候选 + 优化后步骤）。
 * 工作台本身不落库，应用后只写回本页草稿；「创建」仍按草稿落库。
 */
const optimizeVisible = ref(false)
const handleOptimize = () => {
  if (!nlpInstruction.value.trim()) { ElMessage.warning('请输入测试指令（NLP）'); return }
  nlpBeforeOptimize.value = nlpInstruction.value
  optimizeVisible.value = true
}

/** 智能参数化：打开三栏工作台（进入只做本地精确匹配，AI 解析需手动触发） */
const parameterizeVisible = ref(false)
const openParameterize = () => {
  if (!nlpInstruction.value.trim()) { ElMessage.warning('请输入测试指令（NLP）'); return }
  parameterizeVisible.value = true
}

/** 采纳参数化结果：写回描述草稿；气泡已显示时按新文本重建，避免创建时用旧步骤 */
const onParameterizeAdopt = ({ nlp }: { nlp: string }) => {
  syncingFromSteps = true
  nlpInstruction.value = nlp
  if (stepsVisible.value) steps.value = stepsFromText(nlp, steps.value)
  syncingFromSteps = false
  ElMessage.success('参数化结果已采纳，可继续修改后创建用例')
}

/** 放弃优化（未应用就关闭工作台）：只上报采纳统计 */
const onWorkbenchDiscard = ({ optimizeId }: { optimizeId?: string | null }) => {
  void reportOptimizeAdoption(optimizeId, { action: 'discard' })
}

/** 工作台应用：优化后的步骤与替换结果写回描述草稿，气泡与文本同步 */
const onWorkbenchApply = ({ nlp, steps: appliedSteps, optimizeId, candidates, newParameters }: {
  nlp: string
  steps?: BubbleStep[]
  optimizeId?: string | null
  candidates?: Parameters<typeof pick.reset>[0]
  newParameters?: NlpOptimizeNewParameter[]
}) => {
  // 上一批气泡还没创建就被新结果替换：按放弃上报
  void reportOptimizeAdoption(pendingOptimizeId, { action: 'discard' })
  pendingOptimizeId = optimizeId ?? null
  if (!stepsVisible.value) nlpBeforeOptimize.value = nlpBeforeOptimize.value || nlpInstruction.value
  syncingFromSteps = true
  nlpInstruction.value = nlp
  syncingFromSteps = false
  // 应用=用户已确认：清掉「需人工检查 / 待确认」标记，后续详情页不标红
  steps.value = confirmSteps(appliedSteps || [])
  pick.reset(candidates ?? null)
  optimizeMeta.value = {
    appliedParameters: [],
    guessedParameters: [],
    suggestions: [],
    warnings: [],
    summary: `共 ${steps.value.length} 步`,
    newParameters: newParameters || [],
  }
  stepsVisible.value = true
  ElMessage.success('优化结果已应用，可继续修改后创建用例')
}

const undoOptimize = () => {
  void reportOptimizeAdoption(pendingOptimizeId, { action: 'discard' })
  pendingOptimizeId = null
  stepsVisible.value = false
  steps.value = []
  optimizeMeta.value = null
  pick.reset(null)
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
  if (showEntryUrl(selectedLoginMethodId.value, caseEnvId.value) && !validateNoneUrl()) return
  const newLoginError = isNewLoginAccount(selectedLoginMethodId.value)
    ? validateNewAccount(newLogin.value, currentEnv.value?.baseUrl)
    : null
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
  // 双击「确认创建」只建一次
  if (creating.value) return
  const projectId = currentProjectId.value
  if (!projectId || !directoryId.value) { ElMessage.warning('请先选择项目与所属目录'); return }
  const loginMethodId = await resolveAccountId()
  if (loginMethodId === null) return

  creating.value = true
  // 创建即采纳：上报"已应用"，由后端比对出原样保留的 AI 步骤数
  const finalNlp = stepsToNlp(steps.value)
  const adoptedOptimizeId = pendingOptimizeId
  try {
    const created = await caseStore.addCase({
      projectId,
      directoryId: directoryId.value,
      loginMethodId: loginMethodId || undefined,
      name: caseName.value.trim(),
      description: caseDescription.value.trim() || undefined,
      // 优化后的步骤，一步一行；带标记让后端不再二次标准化
      nlp: finalNlp,
      environmentId: caseEnvId.value || undefined,
      // 网址框隐藏（选了账户或执行环境）时不写入用例网址，执行时由登录网址 / 环境地址兜底
      url: showEntryUrl(selectedLoginMethodId.value, caseEnvId.value) ? noneUrl.value.trim() : undefined,
      executionMode: 'NLP',
      nlpOptimized: true,
      caseVariables: caseVariablesDraft.value || undefined,
      caseVariableSources: caseVariableSourcesDraft.value || undefined,
    })
    if (!created) throw new Error('创建测试用例失败')
    if (created.id) {
      void reportOptimizeAdoption(adoptedOptimizeId, { action: 'apply', caseId: created.id, finalNlp })
      // 记住这批气泡的操作类型，进详情页时气泡仍带操作类型
      saveCaseSteps(created.id, steps.value)
    }
    pendingOptimizeId = null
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
  showEntryUrl(selectedLoginMethodId.value, caseEnvId.value) ? [noneUrl.value, nlpInstruction.value] : [nlpInstruction.value],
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
  caseVariablesDraft.value = null
  caseVariableSourcesDraft.value = null
  varsVisible.value = false
  stepsVisible.value = false
  steps.value = []
  optimizeMeta.value = null
  pick.reset(null)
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
  /* 用例变量：折叠标题行 */
  .vars-head { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 4px; }
  .vars-count {
    margin-left: 4px;
    padding: 0 6px;
    border-radius: 8px;
    background: var(--color-bg-hover);
    font-size: 11px;
  }
  .vars-head .el-icon { transition: transform 0.2s; }
  .vars-head .el-icon.is-open { transform: rotate(90deg); }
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

  // 字段名旁的问号提示
  .tip-icon {
    margin-left: 4px;
    font-size: 14px;
    color: var(--color-text-secondary);
    vertical-align: -2px;
    cursor: help;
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

  .action-buttons {
    display: flex;
    justify-content: flex-end;
    gap: 12px;
    padding-top: 4px;

    .el-button + .el-button { margin-left: 0; }
  }
}

// 登录表单的字段行 / 下拉胶囊标记样式在 global.scss（与用例详情「登录方式管理」共用）
.login-new-form {
  margin-top: 12px;
}

// 参与 <el-collapse-transition> 的表单项：用内边距代替外边距，收起时高度才能平滑归零
.collapse-item {
  margin-bottom: 0;
  padding-bottom: 20px;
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
