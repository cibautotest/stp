// 项目类型
export interface Project {
  id?: string
  name: string
  description?: string
  executeServiceUrl?: string
  /** 执行方式：PLATFORM 平台节点（默认）/ LOCAL 本地执行机 */
  executionMode?: 'PLATFORM' | 'LOCAL'
  skywalkingGraphqlUrl?: string
  trafficTaggingEnabled?: boolean
  apiExchangeKafkaEnabled?: boolean
  /** 项目当前环境 ID（项目共享一份） */
  lastEnvironmentId?: string | null
}

/** 项目测试环境：一张嵌套 JSON 变量表（baseUrl + variables） */
export interface Environment {
  id: string
  projectId: string
  name: string
  description?: string
  /** 被测系统基础地址（等价于 variables.baseUrl，后者优先） */
  baseUrl?: string
  /** 环境变量：嵌套 JSON 对象字符串（叶子保留原类型，按路径引用） */
  variables?: string
  /** 域名解析映射：JSON 对象字符串（域名 → IPv4），仅平台节点执行时注入容器 /etc/hosts */
  hostMapping?: string
  /** 变量来源：JSON 对象字符串（变量路径 → manual 手工 / import 导入 / plugin 插件录制），只用于展示 */
  variableSources?: string
  /** 环境默认登录账户（login_methods.id）：未单独指定账户的用例执行时用它登录 */
  defaultLoginMethodId?: string | null
  createdAt?: string
  updatedAt?: string
}

/** 取值来源：执行时传入 / 环境变量 / 用例变量 */
export type PlaceholderSource = 'override' | 'env' | 'case'

/** 环境变量的来源：手工添加 / 文件导入 / 插件录制 */
export type VariableSource = 'manual' | 'import' | 'plugin'

/** POST /params/resolve 结果：每个占位符的取值、来源与解析链 */
export interface PlaceholderResolution {
  values: Record<string, string>
  sources: Record<string, PlaceholderSource>
  unresolved: string[]
  /** 未解析原因（路径 → 说明） */
  unresolvedReasons?: Record<string, string>
  levels: Record<string, { override?: string | null; env?: string | null; case?: string | null }>
  /**
   * 改写建议：不带前缀的占位符在环境里没有、用例变量里有同路径时，
   * 给出建议改写成的带前缀名字（如 `订单.编号` → `case.订单.编号`）
   */
  suggestions?: Record<string, string>
  environmentId?: string | null
  environmentName?: string | null
}

/** 分片缓存（含占位符用例按环境保存） */
export interface CaseCacheShard {
  cacheKey: string
  content: string
}

// 分页结果
export interface PageResult<T> {
  total: number
  page: number
  size: number
  items: T[]
}

/** 执行方式：平台节点 / 本地执行机 */
export type ExecutionDispatchMode = 'PLATFORM' | 'LOCAL'

/** 用例级执行配置（test_cases.executionConfig JSON） */
export interface CaseExecutionConfig {
  dispatchMode: ExecutionDispatchMode
  /** 登录账户 id；空串 = 不登录 */
  loginMethodId: string
  executionMode: 'NLP' | 'YAML' | 'CODE'
  /** true = 无头，false = 有头 */
  headless: boolean
  deepLocate: boolean
  /** 重规划次数（1–50）；null = Midscene 默认 */
  replanningCycleLimit: number | null
  /** 占位符覆盖值（名称 → 取值） */
  params: Record<string, string>
  /** 测试计划执行环境 ID（计划配置时覆盖用例执行环境；空=沿用各用例自身环境） */
  environmentId?: string | null
  /** 测试计划内执行顺序：SERIAL 串行（默认）/ PARALLEL 并行 */
  executionConcurrency?: 'SERIAL' | 'PARALLEL'
}

// 测试用例类型 - 与后端匹配
export interface TestCase {
  id?: string
  project?: string
  projectId?: string
  directoryId?: string
  /** 绑定的登录方式（免登录时为空） */
  loginMethodId?: string
  name?: string
  description?: string
  nlp?: string
  /** 步骤级补充上下文 JSON 稀疏对象（键为 nlp 非空行 0-based 序号，值为 context 文本） */
  stepContexts?: string
  /** 统一步骤列表 JSON 数组字符串（唯一真相源）；每步含 id/type/name/params/description/cacheable/output。nlp 由其派生 */
  steps?: string
  yamlFlow?: string
  /** 测试地址：用例级权威目标地址，执行下发时优先于脚本内 web.url */
  url?: string
  /** 用例执行环境 ID（environments.id）：仅对该用例生效；空 = 不使用环境 */
  environmentId?: string | null
  /** 用例变量：嵌套 JSON 对象字符串（规则同环境变量），引用写法 ${case.路径}；随用例保存 */
  caseVariables?: string | null
  /** 用例变量来源：JSON 对象字符串（变量路径 → manual / import），只用于展示 */
  caseVariableSources?: string | null
  executionMode?: 'NLP' | 'YAML' | 'CODE'
  /** 用例执行配置 JSON 字符串；存量用例为 null，按默认配置执行 */
  executionConfig?: string | null
  script?: string
  scriptStatus?: 'NONE' | 'RECORDED' | 'STALE'
  scriptSourceExecutionId?: string
  scriptRecordedAt?: string
  status?: CaseStatusType
  htmlReportPath?: string
  /** 最近一次手动/创建即执行/批量执行报告 ID（测试计划内报告不写入） */
  lastReportId?: number | null
  /** 最近报告状态（查询时后端补充，用于恢复“执行中”按钮） */
  lastReportStatus?: string | null
  cacheContent?: string
  createdAt?: string
  createdBy?: number
  createdByName?: string
  updatedBy?: number
  updatedByName?: string
  updatedAt?: string
  executedAt?: string
}

// 统一的用例状态类型
export type CaseStatusType = 'PENDING' | 'RUNNING' | 'SUCCESS' | 'FAILED' | 'UNKNOWN'

// 状态显示映射
export const STATUS_CONFIG: Record<CaseStatusType, { label: string; type: string; color: string }> = {
  PENDING: { label: '未执行', type: 'info', color: '#909399' },
  RUNNING: { label: '执行中', type: 'warning', color: '#409EFF' },
  SUCCESS: { label: '成功', type: 'success', color: '#67C23A' },
  FAILED: { label: '失败', type: 'danger', color: '#F56C6C' },
  UNKNOWN: { label: '未知', type: 'warning', color: '#E6A23C' }
}

// 执行结果统计
export interface ExecutionStats {
  totalProjects: number
  totalCases: number
  successCount: number
  failedCount: number
}

// 每日统计
export interface DailyStats {
  date: string
  success: number
  failed: number
}

// 项目近7日数据
export interface ProjectStats {
  project_id: number
  project_name: string
  daily_stats: DailyStats[]
  total: number
  success_rate: number
  min_success_rate: number
  max_success_rate: number
  avg_success_rate: number
}

// 报告类型
export interface Report {
  id?: number
  caseId?: string
  batchId?: string
  executionId?: string
  type?: string
  name?: string
  projectId?: string
  directoryId?: string
  projectName?: string
  /** 执行人用户 ID / 展示名 */
  userId?: number | null
  userName?: string | null
  /** 执行方式：manual / scheduled */
  triggerType?: string | null
  /** 执行所用环境 ID / 名称（环境已删除时名称为空，前端显示"（已删除）"） */
  environmentId?: string | null
  environmentName?: string | null
  startedAt?: string | null
  finishedAt?: string | null
  planReportId?: number | null
  status?: string
  duration?: number
  nlp?: string
  url?: string
  yamlFlow?: string
  /** 本次执行生效的执行配置快照 JSON（报告概览展示） */
  executionConfig?: string | null
  /** 关联用例名称（详情接口补充） */
  caseName?: string | null
  /** 执行配置是否来自关联用例当前配置（历史报告未保存快照时的兜底） */
  executionConfigLegacy?: boolean
  result?: string
  error?: string
  logs?: string
  createdAt?: string
}

export interface PlanReport {
  id?: number
  planId?: string
  planName?: string
  batchId?: string
  name?: string
  projectId?: string
  environmentId?: string | null
  environmentName?: string | null
  /** 本次计划执行配置快照 JSON（空=沿用各用例自身执行配置） */
  executionConfig?: string | null
  /** 执行配置是否来自计划当前配置（历史报告未保存快照时的兜底） */
  executionConfigLegacy?: boolean
  userId?: number | null
  userName?: string | null
  triggerType?: string | null
  status?: string
  startedAt?: string | null
  finishedAt?: string | null
  duration?: number | null
  totalCases?: number
  successCount?: number
  failedCount?: number
  cancelCount?: number
  mergedReportPath?: string | null
  result?: string | null
  createdAt?: string
  updatedAt?: string
  successRate?: number
}

// AI配置
export interface AIConfig {
  baseUrl: string
  apiKey: string
  modelName: string
  modelFamily: string
  browserMode: 'headless' | 'headful'
  /** CODE 执行步骤截图模式：ERROR=仅失败/AI兜底步骤（默认），ALL=全步骤截图 */
  codeScreenshotMode?: 'ERROR' | 'ALL'
  /** 执行规划模型（可选）：由平台随执行请求下发给执行端；execModelName 为空表示未配置 */
  execBaseUrl?: string
  execApiKey?: string
  execModelName?: string
  execModelFamily?: string
  /** 视觉识别模型（优先配置，可选）：可独立配置；执行规划模型未配置时执行沿用视觉识别模型 */
  visionBaseUrl?: string
  visionApiKey?: string
  visionModelName?: string
  visionModelFamily?: string
}

// Flow步骤类型（Midscene 全量 action 类型）
export type FlowStepType =
  | 'ai'        // AI 自动规划（通用）
  | 'aiAct'     // AI 交互（ai 的别名）
  | 'aiTap'     // 点击元素
  | 'aiInput'   // 输入文本
  | 'aiHover'   // 鼠标悬停
  | 'aiScroll'  // 滚动页面
  | 'aiKeyboardPress' // 按键
  | 'aiAssert'  // 断言
  | 'aiWaitFor' // 等待条件
  | 'aiQuery'   // 数据提取
  | 'sleep'     // 固定等待
  | 'javascript' // 执行 JS
  | 'recordToReport' // 记录截图

// Flow步骤
export interface FlowStep {
  type: FlowStepType
  index?: number

  // === 通用 ===
  instruction?: string       // prompt（ai / aiTap / aiInput / aiAssert）

  // === ai ===
  deepThink?: boolean        // 引导深度任务拆解

  // === aiInput ===
  value?: string             // 输入框最终文本内容

  // === sleep ===
  duration?: number          // 等待毫秒数

  // === aiAssert ===
  errorMessage?: string      // 断言失败时的错误信息
  name?: string              // 输出 JSON 中的 key 名称
}

// 单个 Task 定义
export interface TaskItem {
  name: string
  flow: FlowStep[]
  collapsed?: boolean
  continueOnError?: boolean
}

// YAML配置
export interface YamlConfig {
  type: 'web' | 'task' | 'flow'
  url?: string
  timeout?: number
  tasks?: TaskItem[]
}

// API响应类型
export interface ApiResponse<T = any> {
  success: boolean
  data?: T
  message?: string
  error?: string
}

// 批量执行进度 - 单个用例状态
export interface BatchCaseStatus {
  caseId: string
  caseName: string
  executionId: string
  status: 'PENDING' | 'RUNNING' | 'SUCCESS' | 'FAILED'
}

// 批量执行进度响应
export interface BatchProgress {
  batchId: string
  projectId: string
  projectName: string
  total: number
  completed: number
  success: number
  failed: number
  running: number
  /** 等待数：平台节点链路排队中的用例（等待执行节点或等待同作业内的前序用例） */
  waiting?: number
  status: 'RUNNING' | 'COMPLETED'
  cases: BatchCaseStatus[]
  mergedReportUrl?: string
}

/** 执行节点（平台统一调度；列表接口不返回凭证） */
export interface ExecutionNode {
  id: string
  name: string
  maxConcurrent: number
  status: 'ONLINE' | 'OFFLINE' | 'DISABLED'
  cpuCores?: number | null
  memoryMb?: number | null
  localImages: string[]
  runningJobIds: string[]
  agentVersion?: string | null
  dockerVersion?: string | null
  lastHeartbeatAt?: string | null
  createdAt?: string | null
}

export interface NodeCreatePayload {
  name: string
  maxConcurrent?: number
}

/** 创建节点的响应：token 只返回这一次 */
export interface NodeCreateResult {
  id: string
  name: string
  token: string
  maxConcurrent: number
}

/** 执行引擎镜像版本 */
export interface EngineImageVersion {
  id: number
  image: string
  version: string
  isCurrent: number
  publishedBy?: string | null
  publishedAt: string
  remark?: string | null
}

// 批量执行响应
export interface BatchExecuteResult {
  batchId: string
  total: number
  message: string
}

// 用户信息类型
export interface User {
  id: number
  username: string
  password?: string
  displayName: string
  role: 'sysadmin' | 'general'
  status: number
  lastLoginAt?: string
  createdAt?: string
}

// 路由元信息
export interface RouteMeta {
  title: string
  icon?: string
  requiresAuth?: boolean
  role?: string
}
