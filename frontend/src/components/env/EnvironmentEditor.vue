<template>
  <div class="env-editor">
    <div class="env-layout">
      <!-- 左：环境列表 -->
      <div class="env-list">
        <div class="env-list-header">
          <span>测试环境（{{ list.length }}）</span>
          <el-button size="small" type="primary" link @click="startCreate">+ 新增</el-button>
        </div>
        <div class="env-search">
          <el-input v-model="envKeyword" size="small" clearable placeholder="按名称或 baseUrl 搜索" :prefix-icon="Search" />
        </div>
        <div
          v-for="env in filteredList"
          :key="env.id"
          class="env-item"
          :class="{ active: form.id === env.id }"
          @click="select(env)"
        >
          <div class="env-item-name">{{ env.name }}</div>
          <div class="env-item-sub">{{ env.baseUrl || '（未设置 baseUrl）' }}</div>
          <div class="env-item-meta">{{ variableCountOf(env) }} 个变量<template v-if="hostCountOf(env)"> · 域名解析 {{ hostCountOf(env) }} 条</template><template v-if="defaultAccountOf(env)"> · 默认账户 {{ defaultAccountOf(env)?.username || defaultAccountOf(env)?.name }}</template></div>
        </div>
        <div v-if="!list.length && !loading" class="env-empty">暂无环境</div>
        <div v-else-if="!filteredList.length && !loading" class="env-empty">没有匹配的环境</div>
      </div>

      <!-- 右：编辑表单（基本信息 / 环境变量 双视图） -->
      <div class="env-form">
        <div v-if="!form.id && !creating" class="env-empty">选择左侧环境，或点击"新增"</div>
        <template v-else>
          <div class="env-actions">
            <el-button type="primary" :loading="saving" @click="save">保存</el-button>
            <el-button v-if="form.id" type="danger" plain :disabled="deleting" @click="remove">删除</el-button>
            <el-button v-if="creating" @click="creating = false; resetForm()">取消</el-button>
            <span v-if="form.id" class="env-id">ID {{ form.id }}</span>
          </div>
          <el-tabs v-model="activeTab" class="env-tabs">
            <el-tab-pane label="基本信息" name="basic">
              <el-form label-width="90px" size="default" @submit.prevent>
                <el-form-item label="环境名称" required>
                  <el-input v-model="form.name" placeholder="如 SIT / UAT / 灰度" maxlength="50" />
                </el-form-item>
                <el-form-item label="baseUrl" required>
                  <el-input v-model="form.baseUrl" placeholder="http://test1.sit.com（必填，可在用例中用 ${baseUrl} 引用）" maxlength="255" />
                </el-form-item>
                <el-form-item label="描述">
                  <el-input v-model="form.description" type="textarea" :rows="3" placeholder="可选，说明该环境的用途、数据特点等" maxlength="255" show-word-limit />
                </el-form-item>

                <!-- 登录类型取自默认账户的类型；环境只保存"默认账户引用" -->
                <el-form-item label="登录类型">
                  <el-radio-group v-model="loginType" @change="onLoginTypeChange">
                    <el-radio-button label="none">免登录</el-radio-button>
                    <el-radio-button label="cas">CAS 登录</el-radio-button>
                    <el-radio-button label="local">本地登录</el-radio-button>
                  </el-radio-group>
                </el-form-item>
                <el-form-item v-if="loginType !== 'none'" label="默认账户">
                  <div class="login-account">
                    <el-select
                      v-model="form.defaultLoginMethodId"
                      class="login-account-select"
                      placeholder="请选择默认登录账户"
                      :no-data-text="`该项目还没有${loginTypeLabel}账号，可在右侧新建`"
                    >
                      <el-option v-for="m in accountsOfLoginType" :key="m.id" :value="m.id" :label="m.username || m.name">
                        <span>{{ m.username || m.name }}</span>
                        <el-tag size="small" :type="m.cacheStatus === 'cached' ? 'success' : 'info'" class="login-account-tag">
                          {{ m.cacheStatus === 'cached' ? '已缓存' : '未缓存' }}
                        </el-tag>
                      </el-option>
                    </el-select>
                    <el-button link type="primary" @click="newAccountVisible = !newAccountVisible">{{ newAccountVisible ? '收起' : '新建账号' }}</el-button>
                  </div>
                  <div class="login-account-tip">
                    在该环境下执行、且用例自己没有绑定账户时，用这里的账户登录；用例可以随时改绑其它账户
                  </div>
                  <el-collapse-transition>
                  <div v-if="newAccountVisible" class="new-account">
                    <el-input v-model="newAccount.loginUrl" placeholder="登录网址，如 https://sso.example.com/login" />
                    <el-input v-model="newAccount.username" placeholder="账号" />
                    <el-input v-model="newAccount.password" type="password" show-password placeholder="密码" />
                    <el-button type="primary" plain :loading="creatingAccount" @click="saveNewAccount">保存并设为默认</el-button>
                  </div>
                  </el-collapse-transition>
                </el-form-item>
              </el-form>
            </el-tab-pane>

            <el-tab-pane name="vars">
              <template #label>
                环境变量<span v-if="leafCount" class="tab-count">{{ leafCount }}</span>
              </template>

              <div class="var-toolbar">
                <el-radio-group v-model="viewMode" size="small" @change="onViewModeChange">
                  <el-radio-button label="list">列表</el-radio-button>
                  <el-radio-button label="json">JSON</el-radio-button>
                </el-radio-group>
                <span class="var-tip">
                  变量可用 <code>{{ varRefExample }}</code> 引用，支持对象与数组：
                  <code>{{ nestedExample }}</code>
                </span>
                <el-button size="small" plain @click="importVisible = true">导入</el-button>
                <el-dropdown size="small" :disabled="!leafCount" @command="onExport">
                  <el-button size="small" plain :disabled="!leafCount">导出<el-icon class="el-icon--right"><ArrowDown /></el-icon></el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item command="csv">导出 CSV</el-dropdown-item>
                      <el-dropdown-item command="json">导出 JSON</el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
                <el-button v-if="viewMode === 'list'" size="small" type="primary" plain @click="addRow">+ 添加变量</el-button>
              </div>

              <el-alert
                v-if="viewMode === 'list' && opaqueTip"
                class="var-alert"
                type="info"
                :closable="false"
                show-icon
                :title="opaqueTip"
              />

              <div v-show="viewMode === 'list'" class="var-table">
                <div class="var-row var-head">
                  <span>变量路径</span><span>变量值</span><span>来源</span><span>引用</span><span>操作</span>
                </div>
                <div class="var-body">
                  <div v-for="(row, idx) in varRows" :key="idx" class="var-row" :class="{ 'is-error': rowErrors[idx] }">
                    <div class="var-path-cell">
                      <el-input v-model="row.path" placeholder="如 贷款[0].主贷人.姓名" maxlength="200" @change="onRowsChanged" />
                      <div v-if="rowErrors[idx]" class="var-error">{{ rowErrors[idx] }}</div>
                    </div>
                    <el-input v-model="row.value" placeholder="值（一律按文本保存）" maxlength="1000" @change="onRowsChanged" />
                    <div class="var-source">
                      <el-tooltip :content="SOURCE_TIPS[sourceOf(row.path)]" placement="top">
                        <el-tag size="small" :type="sourceOf(row.path) === 'manual' ? 'info' : sourceOf(row.path) === 'import' ? 'warning' : 'success'" effect="plain" disable-transitions>
                          {{ SOURCE_LABELS[sourceOf(row.path)] }}
                        </el-tag>
                      </el-tooltip>
                    </div>
                    <div class="var-ref">
                      <el-button link :type="usageCount(row.path) ? 'primary' : 'info'" @click="openUsage(row.path)">
                        {{ usageCount(row.path) ? `${usageCount(row.path)} 处` : '无引用' }}
                      </el-button>
                    </div>
                    <div class="var-actions">
                      <el-button link type="primary" :disabled="!isValidPath(row.path)" @click="copyRef(row)">复制引用</el-button>
                      <el-button link type="danger" @click="removeRow(idx)">删除</el-button>
                    </div>
                  </div>
                  <div v-if="!varRows.length" class="var-empty">
                    暂无变量，点击"添加变量"；变量路径用 <code>.</code> 表示下一级、<code>[n]</code> 表示数组第 n+1 个元素
                  </div>
                </div>
              </div>

              <div v-show="viewMode === 'json'" class="var-json-layout">
                <div class="var-json-main">
                  <div class="var-json-tip">
                    变量值统一按字符串保存：<code>2222</code> 会存成 <code>"2222"</code>，<code>null</code> 会存成 <code>"null"</code>
                  </div>
                  <JsonVariableEditor
                    ref="jsonEditorRef"
                    v-model="jsonText"
                    :height="jsonHeight"
                    @update:parsed="onJsonParsed"
                    @update:error="onJsonError"
                  />
                </div>
                <aside class="var-json-side">
                  <div class="side-head">
                    <span>变量引用</span>
                    <el-button link size="small" :loading="usageLoading" @click="reloadUsage">刷新</el-button>
                  </div>
                  <div class="side-list">
                    <div
                      v-for="leaf in leafRows"
                      :key="leaf.path"
                      class="side-item"
                      :title="`${leaf.path} = ${leaf.value || '（空值）'}`"
                      @click="openUsage(leaf.path)"
                    >
                      <span class="side-path">{{ leaf.path }}</span>
                      <span class="side-count" :class="{ 'is-zero': !usageCount(leaf.path) }">
                        {{ usageCount(leaf.path) || '—' }}
                      </span>
                    </div>
                    <div v-if="!leafRows.length" class="side-empty">暂无变量</div>
                  </div>
                </aside>
              </div>
            </el-tab-pane>

            <el-tab-pane name="hosts">
              <template #label>
                域名解析<span v-if="hostRows.length" class="tab-count">{{ hostRows.length }}</span>
              </template>
              <div class="host-tip">
                仅平台节点执行时生效：执行节点会在作业容器启动时把下列映射写入容器内 <code>/etc/hosts</code>（本地执行机使用本机 hosts，不受此配置影响）。同一批次混合多环境执行时，同名域名以先提交的用例所属环境为准。
              </div>
              <div class="host-rows">
                <div v-for="(row, idx) in hostRows" :key="idx" class="host-row">
                  <el-input v-model="row.domain" class="host-domain" placeholder="域名，如 test1.sit.com" />
                  <el-input v-model="row.ip" class="host-ip" placeholder="IPv4 地址，如 10.3.71.20" />
                  <el-button link type="danger" class="host-remove" @click="hostRows.splice(idx, 1)">删除</el-button>
                </div>
                <div v-if="!hostRows.length" class="var-empty host-empty">暂无域名解析配置</div>
              </div>
              <div class="host-actions">
                <el-button size="small" type="primary" plain @click="addHostRow">+ 添加一条</el-button>
              </div>
            </el-tab-pane>
          </el-tabs>
        </template>
      </div>
    </div>

    <ImportVariablesDialog
      v-model="importVisible"
      :current-tree="tree"
      @imported="onImported"
    />

    <VariableUsageDialog v-model="usageVisible" :path="usagePath" :cases="usageCases" />
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, watch, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowDown, Search } from '@element-plus/icons-vue'
import { getEnvironments, createEnvironment, updateEnvironment, deleteEnvironment } from '@/api'
import { getVariableUsage, rebuildVariableRefs, getLoginMethods, createLoginMethod, type LoginMethod, type VariableUsageCase } from '@/api/cases'
import { loginTypeOf, resolveDefaultAccount, type EnvLoginType } from '@/utils/loginAccount'
import JsonVariableEditor from './JsonVariableEditor.vue'
import ImportVariablesDialog from './ImportVariablesDialog.vue'
import VariableUsageDialog from './VariableUsageDialog.vue'
import {
  type JsonValue,
  type JsonObject,
  type LeafRow,
  type PathSegment,
  buildTree,
  countLeaves,
  formatPath,
  isValidPath,
  normalizeTree,
  parsePath,
  rowsOfTree,
  validateTree,
  MAX_JSON_LENGTH,
} from '@/utils/variableTree'
import { treeToCsv, treeToJson, hasEmptyContainer, exportFileName } from '@/utils/variableIO'
import type { Environment, VariableSource } from '@/types'

/**
 * 环境编辑器（列表 + 表单）。表单两个页签：基本信息（名称 / baseUrl / 描述）、环境变量（列表 / JSON 双视图）。
 * 双视图共用同一棵嵌套对象真源：
 * - 列表视图编辑叶子路径行，实时重建对象并逐行报冲突；
 * - JSON 视图提供语法高亮 / 行内报错 / 格式化，有语法错误时禁止保存与切换视图。
 * 项目设置页与悬浮窗共用本组件，保存 / 删除成功后 emit('changed')，由宿主刷新下拉与占位符预览。
 */
const props = defineProps<{ projectId: string }>()
const emit = defineEmits<{ (e: 'changed'): void }>()

const list = ref<Environment[]>([])
const envKeyword = ref('')
const filteredList = computed(() => {
  const kw = envKeyword.value.trim().toLowerCase()
  if (!kw) return list.value
  return list.value.filter(env =>
    (env.name || '').toLowerCase().includes(kw) || (env.baseUrl || '').toLowerCase().includes(kw))
})
const loading = ref(false)
const saving = ref(false)
const deleting = ref(false)
const creating = ref(false)
const activeTab = ref<'basic' | 'vars' | 'hosts'>('basic')
const viewMode = ref<'list' | 'json'>('list')
const form = reactive<{ id: string | null; name: string; baseUrl: string; description: string; defaultLoginMethodId: string }>({ id: null, name: '', baseUrl: '', description: '', defaultLoginMethodId: '' })

// ── 登录类型 / 默认账户：账户是项目级资产，环境只保存"默认账户引用" ──
const loginAccounts = ref<LoginMethod[]>([])
const loadLoginAccounts = async () => {
  if (!props.projectId) { loginAccounts.value = []; return }
  try { loginAccounts.value = await getLoginMethods(props.projectId) } catch { loginAccounts.value = [] }
}
const accountById = (id?: string | null) => loginAccounts.value.find(m => m.id === id)
const defaultAccountOf = (env: Environment) => accountById(env.defaultLoginMethodId)
/** 界面上的登录类型单选：由默认账户的类型推出，环境本身不保存这个字段 */
const loginType = ref<EnvLoginType>('none')
const loginTypeLabel = computed(() => (loginType.value === 'cas' ? 'CAS 登录' : '本地登录'))
const accountsOfLoginType = computed(() => loginAccounts.value.filter(m => loginTypeOf(m) === loginType.value))
const onLoginTypeChange = (type: EnvLoginType) => {
  form.defaultLoginMethodId = resolveDefaultAccount(form.defaultLoginMethodId, type, loginAccounts.value)
}
// 账户列表就绪（或被删除）后，默认账户已不存在时按当前登录类型回落
watch(loginAccounts, () => {
  if (form.defaultLoginMethodId && !accountById(form.defaultLoginMethodId)) {
    form.defaultLoginMethodId = resolveDefaultAccount('', loginType.value, loginAccounts.value)
  }
})
const newAccountVisible = ref(false)
const creatingAccount = ref(false)
const newAccount = reactive({ loginUrl: '', username: '', password: '' })
const saveNewAccount = async () => {
  const type = loginType.value
  if (type === 'none') return
  const username = newAccount.username.trim()
  if (!newAccount.loginUrl.trim()) { ElMessage.warning('请输入登录网址'); return }
  if (!username || !newAccount.password) { ElMessage.warning('请输入账号和密码'); return }
  creatingAccount.value = true
  try {
    const created = await createLoginMethod({
      projectId: props.projectId,
      type: type as LoginMethod['type'],
      name: `${type === 'cas' ? 'CAS' : '本地'}登录-${username}`,
      roleName: username,
      loginUrl: newAccount.loginUrl.trim(),
      username,
      password: newAccount.password,
      enabled: 1,
    }) as unknown as LoginMethod
    loginAccounts.value = [created, ...loginAccounts.value]
    form.defaultLoginMethodId = created.id
    Object.assign(newAccount, { loginUrl: '', username: '', password: '' })
    newAccountVisible.value = false
    ElMessage.success('账号已创建并设为默认账户，保存环境后生效')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.error || error?.message || '创建登录账号失败')
  } finally {
    creatingAccount.value = false
  }
}

/** 真源：嵌套变量对象 */
const tree = ref<JsonObject>({})
/** 变量来源：叶子路径 → manual 手工 / import 文件导入 / plugin 插件录制（只用于展示） */
const variableSources = ref<Record<string, VariableSource>>({})
const SOURCE_LABELS: Record<VariableSource, string> = { manual: '手工', import: '导入', plugin: '插件录制' }
const SOURCE_TIPS: Record<VariableSource, string> = {
  manual: '在环境里手工添加或修改的变量',
  import: '通过导入文件加入的变量',
  plugin: '插件录制用例时填写的页面数据',
}
const sourceOf = (path: string): VariableSource => variableSources.value[path] ?? 'manual'
const parseEnvSources = (env: Environment): Record<string, VariableSource> => {
  try {
    const parsed = JSON.parse(env.variableSources || '{}') as Record<string, unknown>
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {}
    const out: Record<string, VariableSource> = {}
    Object.entries(parsed).forEach(([path, value]) => {
      if (value === 'manual' || value === 'import' || value === 'plugin') out[path] = value
    })
    return out
  } catch {
    return {}
  }
}
/** 导入后：新增或取值被改动的变量记为导入，其余保留原来源 */
const markImported = (previous: Record<string, string>, next: JsonObject) => {
  const sources = { ...variableSources.value }
  rowsOfTree(next).forEach((row) => {
    if (previous[row.path] === undefined || previous[row.path] !== row.value) sources[row.path] = 'import'
  })
  variableSources.value = sources
}
/** 列表行（叶子路径 + 值 + 原值） */
const varRows = ref<LeafRow[]>([])
/** 列表行冲突（下标 → 提示） */
const rowErrors = ref<Record<number, string>>({})
/** JSON 文本与语法错误 */
const jsonText = ref('{}')
const jsonError = ref<string | null>(null)
const jsonEditorRef = ref<InstanceType<typeof JsonVariableEditor>>()
const jsonHeight = '420px'
/** 导入弹窗 */
const importVisible = ref(false)

// ── 变量引用（只与叶子路径有关，与环境无关） ──
const usageMap = ref<Record<string, VariableUsageCase[]>>({})
const usageLoading = ref(false)
const usageVisible = ref(false)
const usagePath = ref('')
const usageCases = computed(() => usageMap.value[usagePath.value] ?? [])
/** 引用数（路径没有引用返回 0） */
const usageCount = (path: string) => (path ? usageMap.value[path]?.length ?? 0 : 0)
/** JSON 视图右侧面板：当前变量树的所有叶子 */
const leafRows = computed(() => rowsOfTree(tree.value))

const openUsage = (path: string) => {
  if (!path) return
  usagePath.value = path
  usageVisible.value = true
}

/** 拉取整份项目级引用映射（一次请求，前端按路径取用；环境之间共享同一份统计） */
const loadUsage = async () => {
  if (!props.projectId) { usageMap.value = {}; return }
  usageLoading.value = true
  try {
    const res = await getVariableUsage(props.projectId)
    usageMap.value = res?.usages ?? {}
  } catch (error) {
    console.error('加载变量引用失败:', error)
    usageMap.value = {}
  } finally {
    usageLoading.value = false
  }
}

/** 刷新：重新拉取；若库里还没建过引用索引（历史用例），顺手重建一次 */
const reloadUsage = async () => {
  await loadUsage()
  if (Object.keys(usageMap.value).length) return
  try {
    const res = await rebuildVariableRefs(props.projectId)
    if (res?.updated) {
      ElMessage.success(`已为 ${res.updated} 个用例重建变量引用`)
      await loadUsage()
    }
  } catch {
    /* 重建失败（如无权限）忽略，保持空统计 */
  }
}

/** 占位符写法示例（拼好避免模板里字面 $ 与插值混用） */
const varRefExample = '$' + '{变量路径}'
const nestedExample = '$' + '{贷款[0].主贷人.姓名}'

const leafCount = computed(() => countLeaves(tree.value))

const variableCountOf = (env: Environment) => {
  try {
    return countLeaves(JSON.parse(env.variables || '{}') as JsonValue)
  } catch {
    return 0
  }
}

// ── 域名解析映射（仅平台节点执行时注入容器 /etc/hosts） ──
const hostRows = ref<Array<{ domain: string; ip: string }>>([])
const parseHostMapping = (env: Environment): Array<{ domain: string; ip: string }> => {
  try {
    const parsed = JSON.parse(env.hostMapping || '{}') as Record<string, unknown>
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return []
    return Object.entries(parsed)
      .filter(([, value]) => typeof value === 'string')
      .map(([domain, ip]) => ({ domain, ip: ip as string }))
  } catch {
    return []
  }
}
const hostCountOf = (env: Environment) => parseHostMapping(env).length
const addHostRow = () => {
  hostRows.value.push({ domain: '', ip: '' })
}
const IPV4_RE = /^(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)(\.(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)){3}$/
const HOST_LABEL_RE = /^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/
/** 校验并序列化域名解析行：返回 JSON 字符串（空串表示清除）或首条错误（带行号） */
const buildHostMapping = (): { value?: string; error?: string } => {
  const map: Record<string, string> = {}
  for (let i = 0; i < hostRows.value.length; i++) {
    const rawDomain = (hostRows.value[i].domain || '').trim()
    const rawIp = (hostRows.value[i].ip || '').trim()
    if (!rawDomain && !rawIp) continue
    const line = i + 1
    const domain = rawDomain.toLowerCase()
    if (!domain) return { error: `第 ${line} 行：请填写域名` }
    if (!rawIp) return { error: `第 ${line} 行：请填写 IP` }
    const labels = domain.split('.')
    if (domain.length > 253 || labels.length < 2 || labels.some(label => !HOST_LABEL_RE.test(label))) {
      return { error: `第 ${line} 行：域名不合法（示例 test1.sit.com）` }
    }
    if (domain === 'localhost' || domain.endsWith('.localhost')) return { error: `第 ${line} 行：不允许映射 localhost` }
    if (domain === 'host.docker.internal') return { error: `第 ${line} 行：不允许覆盖 host.docker.internal（平台回调依赖）` }
    if (!IPV4_RE.test(rawIp)) return { error: `第 ${line} 行：仅支持 IPv4 地址（如 10.3.71.20）` }
    if (rawIp.startsWith('127.')) return { error: `第 ${line} 行：不能映射到回环地址（容器内 127.x.x.x 指向容器自身）` }
    if (Object.prototype.hasOwnProperty.call(map, domain)) return { error: `第 ${line} 行：域名重复 ${domain}` }
    map[domain] = rawIp
  }
  if (Object.keys(map).length > 100) return { error: '域名解析最多配置 100 条' }
  return { value: Object.keys(map).length ? JSON.stringify(map) : '' }
}

/** 列表视图无法表达的结构（空对象 / 空数组）：提示改用 JSON 视图 */
const opaqueTip = computed(() =>
  hasEmptyContainer(tree.value) ? '该环境含空对象或空数组，列表视图无法展示这些节点，请切到 JSON 视图编辑' : '')

const resetForm = () => {
  form.id = null
  form.name = ''
  form.baseUrl = ''
  form.description = ''
  form.defaultLoginMethodId = ''
  loginType.value = 'none'
  newAccountVisible.value = false
  tree.value = {}
  varRows.value = []
  variableSources.value = {}
  hostRows.value = []
  rowErrors.value = {}
  jsonText.value = '{}'
  jsonError.value = null
  viewMode.value = 'list'
}

const load = async () => {
  if (!props.projectId) { list.value = []; return }
  loading.value = true
  try {
    const res = await getEnvironments(props.projectId)
    list.value = Array.isArray(res) ? res : []
    void loadUsage()
  } catch (error) {
    console.error('加载环境失败:', error)
    list.value = []
  } finally {
    loading.value = false
  }
}

const parseEnvVariables = (env: Environment): JsonObject => {
  try {
    const parsed = JSON.parse(env.variables || '{}') as JsonValue
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return {}
    // 存量数据里可能存在数字 / null，统一归一化成字符串
    return normalizeTree(parsed) as JsonObject
  } catch {
    return {}
  }
}

const select = (env: Environment) => {
  creating.value = false
  form.id = env.id
  form.name = env.name
  form.baseUrl = env.baseUrl || ''
  form.description = env.description || ''
  form.defaultLoginMethodId = env.defaultLoginMethodId || ''
  loginType.value = loginTypeOf(defaultAccountOf(env))
  newAccountVisible.value = false
  tree.value = parseEnvVariables(env)
  variableSources.value = parseEnvSources(env)
  varRows.value = rowsOfTree(tree.value)
  hostRows.value = parseHostMapping(env)
  rowErrors.value = {}
  jsonText.value = JSON.stringify(tree.value, null, 2)
  jsonError.value = null
  viewMode.value = 'list'
}

const startCreate = () => {
  resetForm()
  activeTab.value = 'basic'
  creating.value = true
}

// ── 列表视图 ──

const addRow = () => {
  varRows.value.push({ path: '', value: '' })
}

const onRowsChanged = () => {
  const built = buildTree(varRows.value)
  rowErrors.value = built.errors
  // 有冲突时保留上一次的合法树，避免把半成品写进真源
  if (!built.firstError) tree.value = normalizeTree(built.root) as JsonObject
  if (viewMode.value === 'json') jsonText.value = JSON.stringify(tree.value, null, 2)
}

// ── 导入 / 导出 ──

/** 导入结果写进草稿（不落库）：同步列表行、JSON 文本与视图 */
const applyTree = (next: JsonObject) => {
  tree.value = normalizeTree(next) as JsonObject
  varRows.value = rowsOfTree(tree.value)
  rowErrors.value = {}
  jsonText.value = JSON.stringify(tree.value, null, 2)
  jsonError.value = null
  activeTab.value = 'vars'
}

const onImported = (next: JsonObject) => {
  const previous = Object.fromEntries(rowsOfTree(tree.value).map((row) => [row.path, row.value]))
  applyTree(next)
  markImported(previous, tree.value)
  ElMessage.success(`已导入 ${countLeaves(tree.value)} 个变量，确认无误后点击"保存"`)
}

const download = (text: string, filename: string, mime: string, withBom = false) => {
  const blob = new Blob(withBom ? ['\uFEFF', text] : [text], { type: `${mime};charset=utf-8` })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  a.click()
  URL.revokeObjectURL(url)
}

const onExport = async (format: string) => {
  if (!leafCount.value) return
  const name = form.name || '环境'
  if (format === 'csv') {
    if (hasEmptyContainer(tree.value)) {
      try {
        await ElMessageBox.confirm(
          'CSV 只有"变量名,变量值"两列，无法表达空对象/空数组，导出后再导入会丢失这些节点。若需要完整结构请导出 JSON。',
          '导出 CSV',
          { type: 'warning', confirmButtonText: '仍要导出', cancelButtonText: '取消' },
        )
      } catch { return }
    }
    // 带 BOM：Excel 双击打开中文不乱码
    download(treeToCsv(tree.value), exportFileName(name, 'csv'), 'text/csv', true)
  } else {
    download(treeToJson(tree.value), exportFileName(name, 'json'), 'application/json')
  }
}

/** 删除数组元素后重排下标；返回发生变化的行数 */
const compactRows = (): number => {
  const counters = new Map<string, number>()
  let changed = 0
  const next: LeafRow[] = varRows.value.map((row) => {
    const parsed = parsePath(row.path)
    if (!parsed.ok) return row
    const segs: PathSegment[] = []
    parsed.segments.forEach((seg) => {
      if ('index' in seg) {
        const parent = segs.length ? formatPath(segs) : '根'
        const idx = counters.get(parent) ?? 0
        counters.set(parent, idx + 1)
        if (idx !== seg.index) changed++
        segs.push({ index: idx })
      } else {
        segs.push(seg)
      }
    })
    return { ...row, path: formatPath(segs) }
  })
  varRows.value = next
  return changed
}

const removeRow = async (idx: number) => {
  const row = varRows.value[idx]
  const parsed = parsePath(row.path || '')
  const inArray = parsed.ok && parsed.segments.some((s) => 'index' in s)
  if (inArray) {
    try {
      await ElMessageBox.confirm(
        `确定删除变量「${row.path}」？\n删除后会重排同一数组内剩余元素的下标，用例中对后续下标（如 贷款[1]）的引用将指向不同数据。`,
        '删除数组内变量',
        { type: 'warning' },
      )
    } catch { return }
  }
  varRows.value.splice(idx, 1)
  const changed = inArray ? compactRows() : 0
  onRowsChanged()
  if (changed) ElMessage.warning(`已重排 ${changed} 处数组下标，请检查用例中的引用`)
}

const copyRef = async (row: LeafRow) => {
  const text = '${' + row.path + '}'
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success(`已复制 ${text}`)
  } catch {
    ElMessage.warning(text)
  }
}

// ── JSON 视图 ──

const onJsonParsed = (value: JsonValue | null) => {
  const root = value && typeof value === 'object' && !Array.isArray(value) ? value as JsonObject : {}
  tree.value = normalizeTree(root) as JsonObject
}

const onJsonError = (message: string | null) => {
  jsonError.value = message
}

const onViewModeChange = async (mode: string | number | boolean | undefined) => {
  if (mode === 'list') {
    if (jsonError.value) {
      viewMode.value = 'json'
      ElMessage.warning('JSON 有语法错误，修正后才能切换到列表视图')
      return
    }
    const bad = validateTree(tree.value)
    if (bad) {
      viewMode.value = 'json'
      ElMessage.warning(bad)
      return
    }
    varRows.value = rowsOfTree(tree.value)
    rowErrors.value = {}
    return
  }
  // 切到 JSON：列表仍有冲突时先修完，避免丢弃未生效的行
  if (Object.keys(rowErrors.value).length) {
    viewMode.value = 'list'
    ElMessage.warning('列表视图存在冲突行，修正后才能切换到 JSON 视图')
    return
  }
  jsonText.value = JSON.stringify(tree.value, null, 2)
}

// ── 保存 / 删除 ──

const currentTree = (): JsonObject => tree.value

const save = async () => {
  if (!form.name.trim()) { activeTab.value = 'basic'; ElMessage.warning('请填写环境名称'); return }
  // 环境地址必填：未填网址的用例以它作为入口地址
  const baseUrl = form.baseUrl.trim()
  if (!baseUrl) { activeTab.value = 'basic'; ElMessage.warning('请填写环境地址 baseUrl'); return }
  if (!/^https?:\/\/\S+$/i.test(baseUrl)) {
    activeTab.value = 'basic'
    ElMessage.warning('环境地址 baseUrl 需以 http:// 或 https:// 开头')
    return
  }
  if (viewMode.value === 'json' && jsonError.value) {
    activeTab.value = 'vars'
    ElMessage.warning(`JSON 语法错误：${jsonError.value}`)
    return
  }
  if (viewMode.value === 'list') {
    onRowsChanged()
    if (Object.keys(rowErrors.value).length) {
      activeTab.value = 'vars'
      const first = Object.keys(rowErrors.value).map(Number).sort((a, b) => a - b)[0]
      ElMessage.warning(`第 ${first + 1} 行：${rowErrors.value[first]}`)
      return
    }
    // 空对象 / 空数组 / null 无法用列表行表达，列表视图保存会丢数据，强制走 JSON 视图
    if (opaqueTip.value) {
      activeTab.value = 'vars'
      viewMode.value = 'json'
      jsonText.value = JSON.stringify(tree.value, null, 2)
      ElMessage.warning('该环境含空对象、空数组或 null 值，请在 JSON 视图确认后保存')
      return
    }
  }
  const root = currentTree()
  const bad = validateTree(root)
  if (bad) { activeTab.value = 'vars'; ElMessage.warning(bad); return }
  const variables = countLeaves(root) ? JSON.stringify(root) : undefined
  if (variables && variables.length > MAX_JSON_LENGTH) {
    activeTab.value = 'vars'
    ElMessage.warning(`环境变量 JSON 长度不能超过 ${MAX_JSON_LENGTH}`)
    return
  }
  const hostBuilt = buildHostMapping()
  if (hostBuilt.error) {
    activeTab.value = 'hosts'
    ElMessage.warning(hostBuilt.error)
    return
  }
  const hostMapping = hostBuilt.value || ''
  // 规范化展示：去掉空行，域名统一小写
  hostRows.value = hostMapping
    ? Object.entries(JSON.parse(hostMapping) as Record<string, string>).map(([domain, ip]) => ({ domain, ip }))
    : []

  saving.value = true
  try {
    const payload = {
      projectId: props.projectId,
      name: form.name.trim(),
      baseUrl,
      description: form.description.trim() || undefined,
      variables,
      // 变量来源随变量一起保存；没有记录的路径后端按手工处理
      variableSources: variables ? JSON.stringify(variableSources.value) : undefined,
      // 域名解析映射：空串表示清除（更新显式置空，新建等同未配置）
      hostMapping,
      // 更新：空串表示清除默认账户；新建：没有选就不传
      defaultLoginMethodId: form.id ? form.defaultLoginMethodId : (form.defaultLoginMethodId || undefined),
    }
    if (form.id) await updateEnvironment(form.id, payload)
    else {
      const created = await createEnvironment(payload as Environment) as unknown as Environment
      if (created?.id) {
        // 新建成功后切到编辑态，避免再次点击保存重复新增环境
        form.id = created.id
        creating.value = false
      }
    }
    ElMessage.success('环境已保存')
    // 回填格式化后的 JSON，让用户立刻看到"值已统一成字符串"的结果
    if (viewMode.value === 'json') jsonText.value = JSON.stringify(tree.value, null, 2)
    await load()
    emit('changed')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.error || error?.message || '保存环境失败')
  } finally {
    saving.value = false
  }
}

const remove = async () => {
  if (!form.id) return
  try {
    await ElMessageBox.confirm(`确定删除环境「${form.name}」？引用它的用例将变为"未设置环境"。`, '删除环境', { type: 'warning' })
  } catch { return }
  deleting.value = true
  try {
    await deleteEnvironment(form.id)
    ElMessage.success('环境已删除')
    resetForm()
    await load()
    emit('changed')
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.error || error?.message || '删除环境失败')
  } finally {
    deleting.value = false
  }
}

onMounted(() => {
  void load()
  void loadLoginAccounts()
})
defineExpose({ reload: load })
</script>

<style scoped lang="scss">
.login-account {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;

  .login-account-select { flex: 1; }
  .login-account-tag { margin-left: 8px; }
}

.login-account-tip {
  width: 100%;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-secondary);
}

.new-account {
  display: grid;
  grid-template-columns: 2fr 1fr 1fr auto;
  gap: 8px;
  width: 100%;
  margin-top: 8px;
}

.env-layout {
  display: flex;
  gap: 16px;
  min-height: 560px;
}
.env-list {
  flex: 0 0 220px;
  border: 1px solid var(--color-border-light);
  border-radius: 6px;
  overflow: auto;
  max-height: 640px;
  background: var(--color-bg-page);
}
.env-list-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 10px 12px;
  font-size: 12px;
  color: var(--color-text-regular);
  border-bottom: 1px solid var(--color-border-light);
  position: sticky;
  top: 0;
  background: var(--color-bg-page);
  z-index: 1;
}
.env-search {
  padding: 8px 10px;
  border-bottom: 1px solid var(--color-border-light);
  position: sticky;
  top: 41px;
  background: var(--color-bg-page);
  z-index: 1;
}
.env-item {
  padding: 10px 12px;
  cursor: pointer;
  border-bottom: 1px solid var(--color-border-extra-light);
  transition: background-color var(--duration-fast) var(--ease-standard);
  &:hover { background: var(--el-color-primary-light-9); }
  &.active { background: var(--el-color-primary-light-9); }
}
.env-item-name { font-size: 13px; font-weight: 600; color: var(--color-text-primary); }
.env-item-sub { font-size: 11px; color: var(--color-text-secondary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.env-item-meta { font-size: 11px; color: var(--color-text-placeholder); margin-top: 2px; }
.env-empty { padding: 20px; color: var(--color-text-secondary); font-size: 12px; }
.env-form { flex: 1; min-width: 0; display: flex; flex-direction: column; }
// 未选中环境时：空状态在右侧区域居中，而不是贴顶的一行小字
.env-form > .env-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 320px;
  font-size: 13px;
}
.env-tabs {
  flex: 1;
  min-height: 0;
  :deep(.el-tabs__content) { padding-top: 4px; }
  :deep(.el-tabs__item) { font-size: 14px; }
}
.tab-count {
  margin-left: 6px;
  padding: 0 6px;
  border-radius: 9px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 11px;
}
.var-toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}
.var-tip {
  flex: 1;
  min-width: 200px;
  font-size: 12px;
  color: var(--color-text-secondary);
  code { color: var(--el-color-primary); background: var(--el-color-primary-light-9); padding: 0 4px; border-radius: 3px; }
}
.var-alert { margin-bottom: 10px; }
.host-tip {
  margin-bottom: 10px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--color-text-secondary);
  code { color: var(--el-color-primary); background: var(--el-color-primary-light-9); padding: 0 4px; border-radius: 3px; }
}
.host-rows { display: flex; flex-direction: column; gap: 8px; }
.host-row { display: flex; align-items: center; gap: 10px; }
.host-domain { flex: 1; min-width: 0; }
.host-ip { width: 220px; }
.host-remove { flex: 0 0 auto; }
.host-empty { padding: 12px 0; }
.host-actions { margin-top: 10px; }
.var-json-tip {
  margin-bottom: 8px;
  font-size: 12px;
  color: var(--color-text-secondary);
  code { color: var(--el-color-primary); background: var(--el-color-primary-light-9); padding: 0 4px; border-radius: 3px; }
}
.var-ref { display: flex; align-items: center; justify-content: center; height: 32px; }
.var-source { display: flex; align-items: center; height: 32px; }
/* JSON 视图：编辑器 + 右侧变量引用面板 */
.var-json-layout { display: flex; gap: 12px; align-items: stretch; }
.var-json-main { flex: 1; min-width: 0; }
.var-json-side {
  flex: 0 0 240px;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--color-border-light);
  border-radius: 6px;
  overflow: hidden;
}
.side-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 10px;
  background: var(--color-bg-page);
  font-size: 12px;
  color: var(--color-text-regular);
}
.side-list { flex: 1; min-height: 0; overflow: auto; }
.side-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 10px;
  border-bottom: 1px solid var(--color-border-extra-light);
  cursor: pointer;
  transition: background-color var(--duration-fast) var(--ease-standard);
  &:hover { background: var(--el-color-primary-light-9); }
}
.side-path {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 12px;
  color: var(--color-text-primary);
}
.side-count {
  flex: 0 0 auto;
  min-width: 22px;
  text-align: center;
  font-size: 11px;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-radius: 9px;
  padding: 0 6px;
  &.is-zero { color: var(--color-text-placeholder); background: var(--color-bg-page); }
}
.side-empty { padding: 20px; text-align: center; color: var(--color-text-secondary); font-size: 12px; }
.var-table {
  border: 1px solid var(--color-border-light);
  border-radius: 6px;
  overflow: hidden;
}
.var-row {
  display: grid;
  grid-template-columns: minmax(180px, 1.2fr) 1fr 68px 78px 130px;
  gap: 10px;
  align-items: start;
  padding: 6px 10px;
  border-bottom: 1px solid var(--color-border-extra-light);
  &:last-child { border-bottom: none; }
  &.is-error { background: var(--el-color-danger-light-9); }
}
.var-head {
  background: var(--color-bg-page);
  font-size: 12px;
  font-weight: 600;
  color: var(--color-text-regular);
  padding-top: 8px;
  padding-bottom: 8px;
}
.var-path-cell { min-width: 0; }
.var-error { margin-top: 2px; font-size: 11px; color: var(--el-color-danger); line-height: 1.4; }
.var-type { margin-top: 2px; font-size: 11px; color: var(--color-text-placeholder); }
.var-actions { display: flex; align-items: center; gap: 2px; height: 32px; }
.var-body { max-height: 420px; overflow: auto; }
.var-empty {
  padding: 24px;
  text-align: center;
  color: var(--color-text-secondary);
  font-size: 12px;
  code { color: var(--el-color-primary); background: var(--el-color-primary-light-9); padding: 0 3px; border-radius: 3px; }
}
.env-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--color-border-light);
}
.env-id { margin-left: auto; font-size: 12px; color: var(--color-text-placeholder); }
</style>
