// ── 用例输入（API 请求体） ──

export interface TestCaseInput {
  id: string;
  name: string;
  yamlScript?: string;
  nlp: string;
  timeout?: number;
  headless?: boolean;
  cacheContent?: string;
  executionMode?: 'NLP' | 'YAML' | 'CODE';
  /** CODE 模式：执行机直接运行的录制脚本（async function run(stp) 形态） */
  script?: string;
  /** CODE 模式步骤截图模式：ERROR=仅失败/AI兜底步骤（默认），ALL=全步骤截图 */
  screenshotMode?: 'ERROR' | 'ALL';
  trafficTaggingEnabled?: boolean;
  kafkaConfig?: KafkaConfig;
  loginMethod?: LoginMethodPayload;
  targetUrl?: string;
  /** 平台解析好的参数值表（${name} → value）。引擎入口用它渲染 nlp / yamlScript / script / targetUrl / 登录方式五字段 */
  params?: Record<string, string>;
  /** 缓存分片标识（含占位符的用例按环境分片：env_{环境ID} / base）。缺省 → 沿用 caseId 单一缓存 */
  cacheKey?: string;
}

// 登录方式负载（type != none 时执行登录阶段，独立缓存 ID：login_{id}）
export interface LoginMethodPayload {
  id: string;
  type: 'none' | 'cas' | 'local';
  loginUrl?: string;
  username?: string;
  password?: string;
  stepsNlp?: string;
  yamlScript?: string;
}

export interface KafkaConfig {
  enabled?: boolean;
  brokers?: string;
  topic?: string;
  clientId?: string;
  username?: string;
  password?: string;
}

// ── 原始 YAML 解析后的结构（Midscene 标准格式） ──

/** agent 配置段（对应 YAML 中的 agent: 节点） */
export interface YamlAgentConfig {
  testId?: string;
  groupName?: string;
  groupDescription?: string;
  generateReport?: boolean;
  autoPrintReportMsg?: boolean;
  reportFileName?: string;
  replanningCycleLimit?: number;
  aiActContext?: string;
  cache?: {
    strategy: string;
    id: string;
  };
}

/** web 配置段（对应 YAML 中的 web: 节点） */
export interface YamlWebConfig {
  url: string;
  serve?: string;
  userAgent?: string;
  viewportWidth?: number;
  viewportHeight?: number;
  deviceScaleFactor?: number;
  cookie?: string;
  waitForNetworkIdle?: {
    timeout: number;
    continueOnNetworkIdleError: boolean;
  };
  output?: string;
  forceSameTabNavigation?: boolean;
}

/** 完整的 YAML 文档结构 */
export interface YamlDoc {
  agent?: YamlAgentConfig;
  web?: YamlWebConfig;
  tasks: Array<{
    name?: string;
    continueOnError?: boolean;
    flow: Array<Record<string, unknown>>;
  }>;
}
