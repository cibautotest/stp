<template>
  <el-dialog
    :model-value="modelValue"
    :title="configMode ? '执行配置' : '执行确认'"
    width="760px"
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @open="onOpen"
  >
    <template #header>
      <div class="ec-header">
        <h3 class="ec-title">{{ configMode ? '执行配置' : '执行确认' }}</h3>
        <span class="ec-subtitle">{{ dialogSubtitle }}</span>
      </div>
    </template>
    <div v-loading="loading">
      <!-- 分区一：用例、环境、登录账户 -->
      <section class="ec-section">
      <!-- 用例行：用例名、执行环境，最右边是浏览器（有头 / 无头）；说明文字收进字段名旁的问号 -->
      <div class="ec-row ec-row-case">
        <span class="ec-label">{{ configScope === 'plan' ? '计划' : '用例' }}</span>
        <span class="ec-c1 ec-case-name">{{ caseName || caseId }}</span>
        <div class="ec-c2 ec-side">
          <span class="ec-inline-label">
            执行环境
            <el-tooltip :content="environmentName ? '环境在用例详情页的“执行环境”中修改并保存' : '该用例未设置环境，脚本里的占位符没有取值，执行时将原样输出；可在用例详情页的“执行环境”里选择'" placement="top">
              <el-icon class="tip-icon"><QuestionFilled /></el-icon>
            </el-tooltip>
          </span>
          <el-select
            v-if="configScope === 'plan'"
            v-model="environmentSelected"
            clearable
            filterable
            placeholder="跟随用例环境"
            class="ec-env-select"
            @change="onEnvironmentChange"
          >
            <el-option v-for="env in environments || []" :key="env.id" :label="env.name" :value="env.id" />
          </el-select>
          <el-tag v-else-if="environmentName" type="primary" effect="plain" size="small">{{ environmentName }}</el-tag>
          <span v-else class="ec-muted">未设置</span>
        </div>
        <div class="ec-c3 ec-side">
          <span class="ec-inline-label">
            浏览器
            <el-tooltip content="有头会弹出浏览器窗口；执行机部署在服务器上时窗口不可见" placement="top">
              <el-icon class="tip-icon"><QuestionFilled /></el-icon>
            </el-tooltip>
          </span>
          <el-radio-group v-model="headlessSelected" class="ec-browser">
            <el-radio-button :label="false">有头</el-radio-button>
            <el-radio-button :label="true">无头</el-radio-button>
          </el-radio-group>
        </div>
      </div>
      <!-- 登录账户：默认是这条用例当前生效的账户（用例绑定 > 环境默认）；选了别的账户直接写回用例 -->
      <template v-if="showLogin">
        <div class="ec-row">
          <span class="ec-label">
            登录账户
            <el-tooltip v-if="!loginMethods?.length" content="该项目还没有登录账户，可在下拉里选择「新建登录账户…」直接添加" placement="top">
              <el-icon class="tip-icon"><QuestionFilled /></el-icon>
            </el-tooltip>
          </span>
          <el-select v-model="loginSelected" class="ec-login">
            <el-option :value="NO_LOGIN_ACCOUNT" label="不登录（直接打开目标网址）" />
            <el-option v-for="m in loginMethods" :key="m.id" :value="m.id" :label="loginOptionLabel(m)">
              <span>{{ loginOptionLabel(m) }}</span>
              <el-tag v-if="m.id === caseLoginMethodId" size="small" type="success" effect="plain" disable-transitions class="ec-login-tag">用例绑定</el-tag>
              <el-tag v-else-if="m.id === environmentDefaultLoginId" size="small" type="info" effect="plain" disable-transitions class="ec-login-tag">环境默认</el-tag>
            </el-option>
            <el-option :value="NEW_LOGIN_ACCOUNT" label="新建登录账户…" />
          </el-select>
        </div>
        <!-- 新建登录账户：原地填写（展开 / 收起带过渡），点「确认执行」时保存并选用，不必跳去项目设置 -->
        <el-collapse-transition>
          <div v-if="isNewLoginAccount(loginSelected)" class="ec-row ec-new-account">
            <span class="ec-label" />
            <NewAccountForm v-model="newAccount" class="ec-new-account-form" :default-login-url="environmentBaseUrl" :resolution="resolution" :environment-name="environmentName" />
          </div>
        </el-collapse-transition>
      </template>
      </section>
      <!-- 分区二：执行方式（配置模式：平台节点 / 本地执行机）→ 执行模式（自然语言 / YAML / 代码） -->
      <section class="ec-section">
      <template v-if="configMode">
        <div class="ec-row">
          <span class="ec-label">
            执行方式
            <el-tooltip content="平台节点：由平台排入作业队列，交给执行节点在一次性容器中执行（固定无头，不读取本机文件）；本地执行机：由执行机地址执行，需要自行部署执行引擎" placement="top">
              <el-icon class="tip-icon"><QuestionFilled /></el-icon>
            </el-tooltip>
          </span>
          <el-radio-group v-model="dispatchModeSelected" class="ec-main">
            <el-radio-button label="PLATFORM">平台节点</el-radio-button>
            <el-radio-button label="LOCAL">本地执行机</el-radio-button>
          </el-radio-group>
        </div>
      </template>
      <div class="ec-row">
        <span class="ec-label">{{ configMode ? '执行模式' : '执行方式' }}</span>
        <el-radio-group v-model="modeSelected" class="ec-main">
          <el-tooltip v-for="o in modeOptions" :key="o.mode" :content="o.reason" :disabled="o.available" placement="top">
            <el-radio-button :label="o.mode" :disabled="!o.available">{{ o.label }}</el-radio-button>
          </el-tooltip>
        </el-radio-group>
      </div>
      <div v-if="configMode && configScope === 'plan'" class="ec-row">
        <span class="ec-label">
          执行顺序
          <el-tooltip content="串行（默认）：上一个用例执行完成后才执行下一个；并行：多个用例同时执行" placement="top">
            <el-icon class="tip-icon"><QuestionFilled /></el-icon>
          </el-tooltip>
        </span>
        <el-radio-group v-model="executionConcurrencySelected" class="ec-main">
          <el-radio-button label="SERIAL">串行</el-radio-button>
          <el-radio-button label="PARALLEL">并行</el-radio-button>
        </el-radio-group>
      </div>
      <div v-if="disabledModeReason" class="ec-row ec-reason">
        <span class="ec-label" />
        <span class="ec-muted">{{ disabledModeReason }}</span>
      </div>
      <el-collapse-transition>
        <div v-if="rememberModeVisible" class="ec-row ec-remember-mode">
          <span class="ec-label" />
          <el-checkbox v-model="rememberMode">设为该用例的默认执行方式</el-checkbox>
          <span class="ec-muted ec-full">写入该用例的执行方式，下次打开默认选中它；不勾只影响本次执行</span>
        </div>
      </el-collapse-transition>
      </section>
      <!-- 分区三：高级（定位精度、参数），默认折叠；点「高级」才展开这两行 -->
      <section class="ec-section">
      <button type="button" class="ec-fold" @click="advancedOpen = !advancedOpen">
        <span class="ec-label ec-fold-title">高级</span>
        <el-icon class="ec-fold-icon" :class="{ 'is-open': advancedOpen }"><ArrowDown /></el-icon>
      </button>
      <el-collapse-transition>
      <div v-show="advancedOpen" class="ec-advanced">
      <div class="ec-row ec-row-run">
        <span class="ec-label">
          定位精度
          <el-tooltip :content="`开启深度定位或增加重规划次数可提高准确率；执行会更慢、模型调用更多。重规划次数留空时用 Midscene 默认值（当前模型为 ${REPLAN_LIMIT_DEFAULT} 次），步骤复杂、经常因反复重规划失败时可适当调大（1–${REPLAN_LIMIT_MAX}）`" placement="top">
            <el-icon class="tip-icon"><QuestionFilled /></el-icon>
          </el-tooltip>
        </span>
        <div class="ec-c1 ec-tuning">
          <span class="ec-tuning-item">
            <span class="ec-tuning-text">深度定位</span>
            <el-switch v-model="deepLocateSelected" aria-label="深度定位" />
          </span>
          <span class="ec-tuning-item ec-tuning-limit">
            重规划次数
            <el-input-number v-model="replanLimit" :min="1" :max="REPLAN_LIMIT_MAX" :step="1" :precision="0" controls-position="right" :placeholder="`默认 ${REPLAN_LIMIT_DEFAULT}`" />
          </span>
        </div>
      </div>
      <!-- 参数：未解析占位符的提示始终显示，不受折叠影响 -->
      <transition name="fade">
        <el-alert
          v-if="unresolved.length"
          type="warning"
          :closable="false"
          show-icon
          class="ec-alert"
          :title="`未解析占位符：${unresolved.join(', ')}（执行时将原样输出）`"
        />
      </transition>
      <div class="ec-row ec-row-params">
      <span class="ec-label">
        参数
        <el-tooltip content="脚本里的占位符及其取值来源（用例变量 / 环境变量）；本次取值留空 = 不覆盖，沿用已保存的取值" placement="top">
          <el-icon class="tip-icon"><QuestionFilled /></el-icon>
        </el-tooltip>
      </span>
      <div class="ec-params">
      <div v-if="rows.length">
        <!-- 三列等宽：都只给最小宽度，剩余宽度由表格平均分配 -->
        <!-- 参数按"用例变量 / 环境变量 / 取不到值"分组（组标题行跨三列），组内每行标注来源 -->
        <el-table :data="rows" size="small" :span-method="spanMethod">
          <el-table-column label="参数" prop="name" min-width="120">
            <template #default="{ row }">
              <span v-if="row.header" class="ec-group">{{ row.header }}</span>
              <code v-else>{{ '${' + row.name + '}' }}</code>
            </template>
          </el-table-column>
          <el-table-column label="来源" min-width="120">
            <template #default="{ row }"><el-tag v-if="!row.header" size="small" :type="sourceType(row.source)" disable-transitions>{{ sourceLabel(row.source) }}</el-tag></template>
          </el-table-column>
          <el-table-column label="本次取值（可改）" min-width="120">
            <template #default="{ row }">
              <el-input v-if="!row.header" v-model="row.value" size="small" :placeholder="row.resolved ?? '（留空不覆盖）'" />
            </template>
          </el-table-column>
        </el-table>
      </div>
      <div v-else class="ec-muted ec-noparams">脚本中没有任何占位符</div>
      </div>
      </div>
      </div>
      </el-collapse-transition>
      </section>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="loading || creatingAccount" @click="confirm">{{ configMode ? '保存配置' : '确认执行' }}</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { QuestionFilled } from '@element-plus/icons-vue'
import { resolvePlaceholders, type LoginMethod } from '@/api'
import { createLoginMethod } from '@/api/cases'
import { buildParamOverrides, variableSourceOf } from '@/utils/placeholder'
import { agentTuningPayload, REPLAN_LIMIT_DEFAULT, REPLAN_LIMIT_MAX } from '@/utils/executionOptions'
import { NO_LOGIN_ACCOUNT, NEW_LOGIN_ACCOUNT, isNewLoginAccount } from '@/utils/loginAccount'
import { emptyNewAccountForm, validateNewAccount, toCreatePayload, type NewAccountFormData } from '@/utils/newLoginAccount'
import NewAccountForm from './NewAccountForm.vue'
import { modeOptionState, resolveRunOptions, type ExecutionMode, type ModeAvailability } from '@/utils/executionOptions'
import type { PlaceholderResolution, PlaceholderSource } from '@/types'

/** 确认执行时交给调用方的选择；loginMethodId 未传表示调用方没有启用账户选择 */
export interface ExecuteConfirmPayload {
  environmentId: string | null
  params: Record<string, string>
  /** 本次执行的执行方式（自然语言 / YAML / 代码） */
  executionMode: ExecutionMode
  /** 本次是否无头执行 */
  headless: boolean
  /** 用户是否勾了"设为该用例的默认执行方式"（仅启用该选项的调用方会收到） */
  rememberMode?: boolean
  /** 空串 = 不登录；其余 = 账户 id（在弹窗里新建的账户保存后是它的 id） */
  loginMethodId?: string
  /** Midscene 深度定位：开启时为 true，关闭时不带该字段（默认开启） */
  deepLocate?: true
  /** Midscene 每步重规划次数上限（1–50）；留空时不带该字段 */
  replanningCycleLimit?: number
  /** 配置模式下选择的执行方式（平台节点 / 本地执行机） */
  dispatchMode?: 'PLATFORM' | 'LOCAL'
  /** 配置模式（计划）下选择的执行顺序 */
  executionConcurrency?: 'SERIAL' | 'PARALLEL'
}

/**
 * 单条执行确认框：显示用例自己的执行环境名、未解析占位符提示、可编辑的参数表（留空 = 不覆盖）。
 * 传入 loginMethods 后还可以换登录账户：默认是当前生效的账户，选了别的由调用方写回用例绑定；
 * 也可以在下拉里选"新建登录账户…"原地填写，确认时保存并选用。
 * 确认后 emit('confirm', payload)，由调用方发起执行；取消不执行。
 * 环境由用例字段决定（仅展示），执行请求不带环境 ID，由后端按用例字段解析。
 */
const props = defineProps<{
  modelValue: boolean
  caseId: string
  caseName?: string
  projectId: string | null | undefined
  /** 用例设置的执行环境（用例字段，仅用于展示与解析预览） */
  environmentId?: string | null
  /** 用例声明的参数（JSON 字符串） */
  paramsJson?: string | null
  /** 用例变量 JSON 字符串（已保存的 test_cases.caseVariables），${case.路径} 按它取值 */
  caseVariables?: string | null
  /** 参与扫描的脚本文本 */
  texts?: string[]
  /** 项目下的登录账户；传入后才显示"登录账户"一栏 */
  loginMethods?: LoginMethod[]
  /** 用例直绑的账户 */
  caseLoginMethodId?: string | null
  /** 所选环境的默认账户 */
  environmentDefaultLoginId?: string | null
  /** 所选环境的地址；有值时新建登录账户的登录网址默认取它 */
  environmentBaseUrl?: string | null
  /** 目标网址；传入（含空串）时，选了"不登录"而网址为空且未选环境会拦截 */
  targetUrl?: string | null
  /** 用例保存的执行方式：作为"执行方式"的默认选中项（空 / 非法 → 自然语言执行） */
  executionMode?: string | null
  /** 浏览器默认选中项：true = 无头，false = 有头（一般传全局浏览器模式是否为 headless） */
  headless?: boolean
  /** YAML 脚本已生成，可按 YAML 执行；缺省视为可用 */
  yamlAvailable?: boolean
  /** 已有可用录制脚本，可按代码脚本执行；缺省视为不可用 */
  codeModeAvailable?: boolean
  /** 是否允许把所选执行方式写回为用例默认（显示"设为该用例的默认执行方式"） */
  canRememberMode?: boolean
  /** 配置模式：保存用例级执行配置（标题/按钮、显示执行方式选择，不显示"设为默认执行方式"） */
  configMode?: boolean
  /** 配置作用域：case（默认，单用例）/ plan（测试计划，保存后覆盖计划内用例配置） */
  configScope?: 'case' | 'plan'
  /** 配置模式（计划）下的可选执行环境列表 */
  environments?: { id: string; name: string }[]
  /** 配置模式（计划）下初始选中的执行环境 ID */
  selectedEnvironmentId?: string | null
  /** 配置模式（计划）下初始执行顺序 */
  executionConcurrency?: 'SERIAL' | 'PARALLEL'
  /** 配置模式下初始选中的登录账户 id（空串 = 不登录）；未传时沿用执行确认框规则 */
  selectedLoginMethodId?: string | null
  /** 配置模式下初始深度定位（默认开启） */
  deepLocate?: boolean
  /** 配置模式下初始重规划次数；空 = 默认 */
  replanningCycleLimit?: number | null
  /** 配置模式下初始执行方式（平台节点 / 本地执行机） */
  dispatchMode?: 'PLATFORM' | 'LOCAL'
  /** 配置模式下参数覆盖初始值（占位符名称 → 取值） */
  paramOverrides?: Record<string, string>
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'confirm', payload: ExecuteConfirmPayload): void
}>()

const loading = ref(false)
const resolution = ref<PlaceholderResolution | null>(null)
const dialogSubtitle = computed(() => {
  if (props.configMode && props.configScope === 'plan') {
    return '配置并保存后，执行本计划将按此配置覆盖计划内用例自己的执行配置；清除配置后则沿用各用例自身配置'
  }
  if (props.configMode) return '配置并保存后，点击「执行」将直接按此配置执行；仅对本用例生效'
  return '核对以下设置后执行；执行方式、浏览器与定位精度的选择只对本次执行生效'
})
/** 参数表的一行；header 非空表示组标题行（跨三列，不可编辑） */
interface ParamRow { name: string; source: PlaceholderSource | 'unresolved'; resolved?: string; value: string; header?: string }
const rows = ref<ParamRow[]>([])
/** 组标题行跨全部列，其余行各占一格 */
const spanMethod = ({ row, columnIndex }: { row: ParamRow; columnIndex: number }) =>
  row.header ? (columnIndex === 0 ? [1, 3] : [0, 0]) : [1, 1]
const unresolved = ref<string[]>([])
const environmentName = ref<string | null>(null)
const localEnvId = ref<string | null>(null)
const environmentSelected = ref('')
const executionConcurrencySelected = ref<'SERIAL' | 'PARALLEL'>('SERIAL')

// ── 登录账户 ──
const loginSelected = ref('')
const showLogin = computed(() => Array.isArray(props.loginMethods))
/** 下拉里选"新建登录账户…"时填写的表单；点确认执行时保存 */
const newAccount = ref<NewAccountFormData>(emptyNewAccountForm())
const creatingAccount = ref(false)

// ── Midscene 调优（深度定位 / 重规划次数）：每次打开都回到默认（深度定位开启 / 重规划次数留空） ──
const deepLocateSelected = ref(true)
const replanLimit = ref<number | null>(null)
// 「高级」分区（定位精度、参数）默认折叠，每次打开都收起
const advancedOpen = ref(false)

const loginOptionLabel = (m: LoginMethod) =>
  `${m.type === 'cas' ? 'CAS' : m.type === 'local' ? '本地' : '免登录'} · ${m.username || m.name}`

// ── 执行方式 / 有头无头 ──
const modeSelected = ref<ExecutionMode>('NLP')
const headlessSelected = ref(true)
const dispatchModeSelected = ref<'PLATFORM' | 'LOCAL'>('PLATFORM')
const rememberMode = ref(false)
const availability = computed<ModeAvailability>(() => ({
  yaml: props.yamlAvailable !== false,
  code: props.codeModeAvailable === true,
}))
const modeOptions = computed(() => modeOptionState(availability.value))
const disabledModeReason = computed(() =>
  modeOptions.value.filter(o => !o.available).map(o => `${o.label}：${o.reason}`).join('；'))
/** 用例当前保存的执行方式（CODE 脚本不可用时按 NLP 看，与详情页的取值一致由调用方保证） */
const savedMode = computed<ExecutionMode>(() => (props.executionMode === 'YAML' || props.executionMode === 'CODE' ? props.executionMode : 'NLP'))
const rememberModeVisible = computed(() => !props.configMode && props.canRememberMode === true && modeSelected.value !== savedMode.value)

const sourceType = (s: PlaceholderSource | 'unresolved') => s === 'env' ? 'primary' : s === 'override' ? 'success' : s === 'case' ? 'info' : 'warning'
const sourceLabel = (s: PlaceholderSource | 'unresolved') => s === 'env' ? '环境变量' : s === 'override' ? '执行传入' : s === 'case' ? '用例变量' : '取不到值'

/** 参数分组：用例变量 → 环境变量 → 取不到值；执行传入的行跟随其变量所属的组 */
const groupOf = (name: string, source: PlaceholderSource | 'unresolved'): 'case' | 'env' | 'unresolved' =>
  source === 'unresolved' ? 'unresolved' : variableSourceOf(name)
const GROUP_ORDER = ['case', 'env', 'unresolved'] as const
const GROUP_LABEL: Record<'case' | 'env' | 'unresolved', string> = { case: '用例变量', env: '环境变量', unresolved: '取不到值' }

const load = async () => {
  if (!props.projectId) return
  loading.value = true
  try {
    const overrides = props.configMode ? props.paramOverrides : undefined
    const res = await resolvePlaceholders({
      projectId: props.projectId,
      environmentId: localEnvId.value || undefined,
      caseVariables: props.caseVariables || undefined,
      texts: props.texts || [],
    }) as unknown as PlaceholderResolution
    resolution.value = res
    unresolved.value = res.unresolved || []
    environmentName.value = res.environmentName ?? null
    const names = Array.from(new Set([...Object.keys(res.values || {}), ...unresolved.value]))
    const grouped = new Map<string, ParamRow[]>()
    for (const name of names) {
      const source = res.sources?.[name] || 'unresolved'
      const group = groupOf(name, source)
      if (!grouped.has(group)) grouped.set(group, [])
      const rawValue = overrides?.[name]
      grouped.get(group)!.push({ name, source, resolved: res.values?.[name], value: typeof rawValue === 'string' ? rawValue : '' })
    }
    const out: ParamRow[] = []
    for (const group of GROUP_ORDER) {
      const list = grouped.get(group)
      if (!list?.length) continue
      out.push({ name: '', source: 'unresolved', value: '', header: `${GROUP_LABEL[group]}（${list.length}）` })
      out.push(...list)
    }
    rows.value = out
  } catch (error: any) {
    console.error('解析占位符失败:', error)
  } finally {
    loading.value = false
  }
}

const onEnvironmentChange = () => {
  if (props.configScope !== 'plan') return
  localEnvId.value = environmentSelected.value || null
  load()
}

const onOpen = () => {
  // 环境取用例自己的设置（用例字段）
  localEnvId.value = props.environmentId || null
  rows.value = []
  unresolved.value = []
  newAccount.value = emptyNewAccountForm()
  advancedOpen.value = false
  rememberMode.value = false
  if (props.configMode) {
    // 配置模式：以用例保存的执行配置为初值；无配置时沿用默认配置
    environmentSelected.value = props.selectedEnvironmentId || props.environmentId || ''
    if (props.configScope === 'plan') localEnvId.value = environmentSelected.value || null
    executionConcurrencySelected.value = props.executionConcurrency === 'PARALLEL' ? 'PARALLEL' : 'SERIAL'
    loginSelected.value = props.selectedLoginMethodId ? props.selectedLoginMethodId : NO_LOGIN_ACCOUNT
    deepLocateSelected.value = props.deepLocate !== false
    replanLimit.value = typeof props.replanningCycleLimit === 'number' ? props.replanningCycleLimit : null
    dispatchModeSelected.value = props.dispatchMode === 'LOCAL' ? 'LOCAL' : 'PLATFORM'
    const matched = modeOptionState(availability.value).find(o => o.mode === (props.executionMode || 'NLP').toUpperCase())
    modeSelected.value = matched && matched.available ? matched.mode : 'NLP'
    headlessSelected.value = typeof props.headless === 'boolean' ? props.headless : false
  } else {
    // 账户默认用当前生效的那个（用例绑定 > 环境默认）；
    // "不登录"用哨兵值：空字符串会被下拉当成未选择而显示占位文字
    loginSelected.value = props.caseLoginMethodId || props.environmentDefaultLoginId || NO_LOGIN_ACCOUNT
    deepLocateSelected.value = true
    replanLimit.value = null
    dispatchModeSelected.value = 'PLATFORM'
    // 执行方式默认用用例自己保存的（不可用时回退），浏览器默认跟全局配置；每次打开都不勾"设为默认"
    const run = resolveRunOptions(props.executionMode, props.headless === false ? 'headful' : 'headless', availability.value)
    modeSelected.value = run.executionMode
    headlessSelected.value = run.headless
  }
  load()
}
watch(() => props.modelValue, (v) => { if (v) onOpen() }, { immediate: true })

const confirm = async () => {
  // 界面上用哨兵值表示"不登录"，交给调用方时空串 = 不登录
  let loginId = loginSelected.value === NO_LOGIN_ACCOUNT ? '' : loginSelected.value
  // 选了"新建登录账户…"：先校验并保存，再用新账户执行
  if (isNewLoginAccount(loginSelected.value)) {
    const error = validateNewAccount(newAccount.value, props.environmentBaseUrl)
    if (error) { ElMessage.warning(error); return }
    if (!props.projectId) { ElMessage.warning('缺少项目信息，无法新建登录账户'); return }
    creatingAccount.value = true
    try {
      const created = await createLoginMethod(toCreatePayload(newAccount.value, props.projectId, props.environmentBaseUrl))
      loginId = created.id
    } catch (e: any) {
      ElMessage.error(e?.response?.data?.error || e?.message || '保存登录账户失败')
      return
    } finally {
      creatingAccount.value = false
    }
  }
  // 选了"不登录"就没有登录网址做入口：未选执行环境时必须有用例自己的目标网址；
  // 选了环境则由后端按环境地址兜底（配置模式允许先保存配置，执行时再校验）
  if (!props.configMode && showLogin.value && !loginId && !props.environmentId && props.targetUrl !== undefined && props.targetUrl !== null
      && !props.targetUrl.trim()) {
    ElMessage.warning('选择"不登录"时必须有目标网址，或为用例选择执行环境')
    return
  }
  // 不带环境 ID：后端按用例字段解析，环境已删除时自动按"无环境"执行而不是 400
  emit('confirm', {
    environmentId: props.configScope === 'plan' ? (environmentSelected.value || null) : null,
    params: buildParamOverrides(rows.value),
    executionMode: modeSelected.value,
    headless: headlessSelected.value,
    ...(props.canRememberMode === true && !props.configMode ? { rememberMode: rememberMode.value } : {}),
    ...(showLogin.value ? { loginMethodId: loginId } : {}),
    ...(props.configMode ? { dispatchMode: dispatchModeSelected.value } : {}),
    ...(props.configMode && props.configScope === 'plan' ? { executionConcurrency: executionConcurrencySelected.value } : {}),
    ...agentTuningPayload({ deepLocate: deepLocateSelected.value, replanningCycleLimit: replanLimit.value }),
  })
  emit('update:modelValue', false)
}
</script>

<style scoped lang="scss">
// 标题：比默认的弹窗标题更醒目
.ec-header {
  display: flex;
  align-items: baseline;
  gap: 12px;
  flex-wrap: wrap;
  padding-right: 24px;
}
.ec-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--color-text-primary);
}
.ec-subtitle { font-size: 12px; color: var(--color-text-secondary); }
.ec-env-select { width: 200px; }
// 分区之间留出间距并用细分隔线区分
.ec-section + .ec-section {
  margin-top: 20px;
  padding-top: 20px;
  border-top: 1px solid var(--color-border-extra-light);
}
.ec-section > .ec-row:last-child { margin-bottom: 0; }
.ec-advanced > .ec-row:last-child { margin-bottom: 0; }
// 每行是同一套网格：字段名列（80px + 10px 间距）+ 三等分的内容列；不带列间距，参数表的三列才能与上面各行的三列完全重合
.ec-row {
  display: grid;
  grid-template-columns: 90px repeat(3, minmax(0, 1fr));
  align-items: center;
  margin-bottom: 12px;
  font-size: 13px;
}
// 字段名：加大加粗、字号统一，小于弹窗标题
.ec-label { grid-column: 1; min-width: 0; padding-right: 10px; box-sizing: border-box; font-size: 14px; font-weight: 600; color: var(--color-text-primary); }
// 内容列：第一、二、三列；跨满三列
.ec-c1 { grid-column: 2; min-width: 0; }
.ec-c2 { grid-column: 3; min-width: 0; }
.ec-c3 { grid-column: 4; min-width: 0; }
.ec-full, .ec-main { grid-column: 2 / -1; min-width: 0; }
.ec-main.el-radio-group {
  display: flex;
  flex-wrap: nowrap;
  &:deep(.el-radio-button) { flex: 1; }
  &:deep(.el-radio-button__inner) { width: 100%; }
}
.ec-login { grid-column: 2 / -1; width: 100%; min-width: 0; }
// 定位精度展开后的内容：两个控件分别落在第一列和第三列
.ec-tuning { display: contents; }
.ec-tuning-item { display: inline-flex; align-items: center; gap: 8px; font-size: 13px; color: var(--color-text-primary); white-space: nowrap; }
.ec-tuning-text { color: var(--color-text-regular); }
.ec-tuning-limit { grid-column: 4; }
.ec-tuning-limit .el-input-number { width: 120px; }
// 行内的第二项（执行环境、浏览器）
.ec-side {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.ec-browser { flex: none; flex-wrap: nowrap; }
.ec-login-tag { margin-left: 8px; }
.ec-new-account { align-items: start; margin-bottom: 4px; }
.ec-new-account-form { grid-column: 2 / -1; min-width: 0; margin-bottom: 8px; }
.ec-remember-mode {
  .ec-muted { grid-column: 2 / -1; }
}
// 行内第二项的字段名：固定宽度且不折行
.ec-inline-label {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  flex: none;
  width: 76px;
  white-space: nowrap;
  font-size: 14px;
  font-weight: 600;
  color: var(--color-text-primary);
}
// 「浏览器」后面紧跟单选按钮，字段名按内容宽度显示
.ec-c3 .ec-inline-label { width: auto; }
// 可折叠分区的标题：字段名的位置，整行可点，最右是展开 / 收起箭头
.ec-fold {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  margin: 0 0 12px;
  padding: 0;
  border: 0;
  background: none;
  text-align: left;
  cursor: pointer;
  font: inherit;
  &:focus { outline: none; }
  &:hover .ec-fold-title { color: var(--color-primary); }
}
.ec-fold-title { display: inline-flex; align-items: center; gap: 2px; transition: color var(--transition-fast, 0.15s ease); }
.ec-fold-icon {
  font-size: 14px;
  color: var(--color-text-secondary);
  transition: transform var(--transition-base, 0.25s ease);
  &.is-open { transform: rotate(180deg); }
}
// 参数表从第一列内容的位置开始，占满三列
.ec-params { grid-column: 2 / -1; min-width: 0; }
.ec-row-params { align-items: start; }
// 字段名旁的问号：弱化显示，悬停加深
.tip-icon {
  font-size: 14px;
  color: var(--color-text-placeholder, var(--color-text-secondary));
  cursor: help;
  transition: color var(--transition-fast, 0.15s ease);
  &:hover { color: var(--color-primary); }
}
.ec-reason { margin-top: -6px; }
.ec-muted { color: var(--color-text-secondary); font-size: 12px; }
.ec-alert { margin-bottom: 12px; }
.ec-noparams { margin-top: 8px; }
.ec-group { font-weight: 600; color: var(--color-text-regular); }
code {
  background: var(--color-bg-page);
  padding: 0 6px;
  border-radius: 3px;
  font-family: Consolas, 'Courier New', monospace;
}
</style>
