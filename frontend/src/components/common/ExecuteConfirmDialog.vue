<template>
  <el-dialog
    :model-value="modelValue"
    title="执行确认"
    width="640px"
    :close-on-click-modal="false"
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @open="onOpen"
  >
    <div v-loading="loading">
      <div class="ec-row">
        <span class="ec-label">用例</span>
        <span>{{ caseName || caseId }}</span>
      </div>
      <div class="ec-row">
        <span class="ec-label">执行环境</span>
        <el-tag v-if="environmentName" type="primary" effect="plain">{{ environmentName }}</el-tag>
        <span v-else class="ec-muted">该用例未设置环境（占位符无值，执行时将原样输出）</span>
        <span class="ec-muted ec-hint">环境在用例详情页的"执行环境"中修改并保存</span>
      </div>
      <!-- 登录账户：默认是这条用例当前生效的账户（用例绑定 > 环境默认）；换一个只影响本次执行 -->
      <template v-if="showLogin">
        <div class="ec-row">
          <span class="ec-label">登录账户</span>
          <el-select v-model="loginSelected" class="ec-login">
            <el-option :value="NO_LOGIN_ACCOUNT" label="不登录（直接打开目标网址）" />
            <el-option v-for="m in loginMethods" :key="m.id" :value="m.id" :label="loginOptionLabel(m)">
              <span>{{ loginOptionLabel(m) }}</span>
              <el-tag v-if="m.id === caseLoginMethodId" size="small" type="success" effect="plain" disable-transitions class="ec-login-tag">用例绑定</el-tag>
              <el-tag v-else-if="m.id === environmentDefaultLoginId" size="small" type="info" effect="plain" disable-transitions class="ec-login-tag">环境默认</el-tag>
            </el-option>
          </el-select>
        </div>
        <el-collapse-transition>
          <div v-if="loginDiffersFromBinding" class="ec-row ec-remember">
            <el-checkbox v-model="rememberLogin">后续都用这个账户</el-checkbox>
            <span class="ec-muted">写入该用例的登录账户，之后点"执行"直接按它运行，不需要再在这里确认</span>
          </div>
        </el-collapse-transition>
      </template>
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
      <div v-if="rows.length" class="ec-params">
        <div class="ec-sub">参数（留空 = 不覆盖，沿用环境取值）</div>
        <el-table :data="rows" size="small">
          <el-table-column label="参数" prop="name" width="160">
            <template #default="{ row }"><code>{{ '${' + row.name + '}' }}</code></template>
          </el-table-column>
          <el-table-column label="来源" width="110">
            <template #default="{ row }"><el-tag size="small" :type="sourceType(row.source)" disable-transitions>{{ sourceLabel(row.source) }}</el-tag></template>
          </el-table-column>
          <el-table-column label="本次取值（可改）">
            <template #default="{ row }">
              <el-input v-model="row.value" size="small" :placeholder="row.resolved ?? '（留空不覆盖）'" />
            </template>
          </el-table-column>
        </el-table>
      </div>
      <div v-else class="ec-muted ec-noparams">脚本中没有任何占位符</div>
    </div>
    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="loading" @click="confirm">确认执行</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { resolvePlaceholders, type LoginMethod } from '@/api'
import { buildParamOverrides } from '@/utils/placeholder'
import { NO_LOGIN_ACCOUNT } from '@/utils/loginAccount'
import type { PlaceholderResolution, PlaceholderSource } from '@/types'

/** 确认执行时交给调用方的选择；loginMethodId 未传表示调用方没有启用账户选择 */
export interface ExecuteConfirmPayload {
  environmentId: string | null
  params: Record<string, string>
  /** 空串 = 不登录；其余 = 账户 id */
  loginMethodId?: string
  /** 用户是否勾了"后续都用这个账户" */
  rememberLogin?: boolean
}

/**
 * 单条执行确认框：显示用例自己的执行环境名、未解析占位符提示、可编辑的参数表（留空 = 不覆盖）。
 * 传入 loginMethods 后还可以换登录账户：默认是当前生效的账户，换一个只影响本次执行；
 * 勾选"后续都用这个账户"则由调用方把它写回用例绑定。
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
  /** 参与扫描的脚本文本 */
  texts?: string[]
  /** 项目下的登录账户；传入后才显示"登录账户"一栏 */
  loginMethods?: LoginMethod[]
  /** 用例直绑的账户 */
  caseLoginMethodId?: string | null
  /** 所选环境的默认账户 */
  environmentDefaultLoginId?: string | null
  /** 目标网址；传入（含空串）时，选了"不登录"而网址为空会拦截 */
  targetUrl?: string | null
}>()
const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'confirm', payload: ExecuteConfirmPayload): void
}>()

const loading = ref(false)
const resolution = ref<PlaceholderResolution | null>(null)
const rows = ref<Array<{ name: string; source: PlaceholderSource | 'unresolved'; resolved?: string; value: string }>>([])
const unresolved = ref<string[]>([])
const environmentName = ref<string | null>(null)
const localEnvId = ref<string | null>(null)

// ── 登录账户 ──
const loginSelected = ref('')
const rememberLogin = ref(false)
const showLogin = computed(() => Array.isArray(props.loginMethods))
/** 当前生效的账户：用例直绑 > 环境默认 */
const loginDiffersFromBinding = computed(() => showLogin.value && loginSelected.value !== (props.caseLoginMethodId || ''))

const loginOptionLabel = (m: LoginMethod) =>
  `${m.type === 'cas' ? 'CAS' : m.type === 'local' ? '本地' : '免登录'} · ${m.username || m.name}`

const sourceType = (s: PlaceholderSource | 'unresolved') => s === 'env' ? 'primary' : s === 'override' ? 'success' : 'warning'
const sourceLabel = (s: PlaceholderSource | 'unresolved') => s === 'env' ? '环境变量' : s === 'override' ? '执行传入' : '取不到值'

const load = async () => {
  if (!props.projectId) return
  loading.value = true
  try {
    const res = await resolvePlaceholders({
      projectId: props.projectId,
      environmentId: localEnvId.value || undefined,

      texts: props.texts || [],
    }) as unknown as PlaceholderResolution
    resolution.value = res
    unresolved.value = res.unresolved || []
    environmentName.value = res.environmentName ?? null
    const names = Array.from(new Set([...Object.keys(res.values || {}), ...unresolved.value]))
    rows.value = names.map((name) => ({
      name,
      source: res.sources?.[name] || 'unresolved',
      resolved: res.values?.[name],
      value: '',
    }))
  } catch (error: any) {
    console.error('解析占位符失败:', error)
  } finally {
    loading.value = false
  }
}

const onOpen = () => {
  // 环境取用例自己的设置（用例字段）
  localEnvId.value = props.environmentId || null
  rows.value = []
  unresolved.value = []
  // 账户默认用当前生效的那个（用例绑定 > 环境默认），每次打开都不勾"记住"；
  // "不登录"用哨兵值：空字符串会被下拉当成未选择而显示占位文字
  loginSelected.value = props.caseLoginMethodId || props.environmentDefaultLoginId || NO_LOGIN_ACCOUNT
  rememberLogin.value = false
  load()
}
watch(() => props.modelValue, (v) => { if (v) onOpen() }, { immediate: true })

const confirm = () => {
  // 界面上用哨兵值表示"不登录"，交给调用方时空串 = 不登录
  const loginId = loginSelected.value === NO_LOGIN_ACCOUNT ? '' : loginSelected.value
  // 选了"不登录"就没有登录网址做入口，必须有用例自己的目标网址
  if (showLogin.value && !loginId && props.targetUrl !== undefined && props.targetUrl !== null
      && !props.targetUrl.trim()) {
    ElMessage.warning('选择"不登录"时必须有目标网址，请先在用例详情页填写')
    return
  }
  // 不带环境 ID：后端按用例字段解析，环境已删除时自动按"无环境"执行而不是 400
  emit('confirm', {
    environmentId: null,
    params: buildParamOverrides(rows.value),
    ...(showLogin.value ? { loginMethodId: loginId, rememberLogin: rememberLogin.value } : {}),
  })
  emit('update:modelValue', false)
}
</script>

<style scoped lang="scss">
.ec-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  font-size: 13px;
}
.ec-label { width: 70px; flex: none; color: var(--color-text-secondary); }
.ec-login { flex: 1; }
.ec-login-tag { margin-left: 8px; }
.ec-remember {
  flex-wrap: wrap;
  .ec-muted { flex-basis: 100%; padding-left: 24px; }
}
.ec-hint { margin-left: auto; }
.ec-muted { color: var(--color-text-secondary); font-size: 12px; }
.ec-alert { margin-bottom: 12px; }
.ec-sub { font-size: 12px; color: var(--color-text-regular); margin-bottom: 6px; }
.ec-noparams { margin-top: 8px; }
code {
  background: var(--color-bg-page);
  padding: 0 6px;
  border-radius: 3px;
  font-family: Consolas, 'Courier New', monospace;
}
</style>
