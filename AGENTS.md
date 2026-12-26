# AGENTS.md — 智能测试中台（STP）

> 给 AI 编码代理 / 新成员的项目说明书。以**代码现状**为准整理（2026-11），与 `README.md` 不一致处以本文为准，差异见第 9 节。

## 1. 项目定位

**智能测试中台（Smart Testing Platform / STP）**：用自然语言描述测试意图，由多模态大模型（Midscene）驱动浏览器完成 UI 自动化，并串联接口报文、链路追踪与根因分析。

核心思路：**"单个 case 微小提升，批量场景大幅提升"**——用 NLP + 视觉定位替代手写选择器脚本，屏蔽页面差异；用缓存回放减少大模型推理，压降算力成本。

四类用户可见产物：

| 产物 | 位置 | 端口 |
|---|---|---|
| Web 前端 | `frontend/` | 3000 |
| API 网关（Spring Cloud Gateway） | `backend/gateway-service/` | 8080 |
| 业务后端 platform-service（Spring Boot） | `backend/platform-service/` | 8081 |
| 注册中心 Eureka | `backend/eureka-server/` | 8761 |
| 执行引擎 execute-service（Node + Playwright + Midscene） | `execute-service/` | **3001** |
| Chrome 侧边栏插件（MV3，基于 Midscene 1.92 二开） | `测试用例可视化插件-v1.92/` | — |

## 2. 技术架构

```
浏览器 ──> 前端 Vue3 :3000 ──> 网关 :8080 ──┬──> platform-service :8081 (Eureka :8761) ──> MySQL uitest :3306
   │                                         └──> execute-service :3001 ──> Chrome(Playwright) + 大模型
Chrome 插件 ───────────────────────────────────────┘                 ├──> Kafka :9092（可选，接口报文观测）
                                                                        └──> SkyWalking GraphQL（可选，trace/日志）
```

### 2.1 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Java **11**（enforcer 锁定 `[11,12)`）、Spring Boot 2.7.18、Spring Cloud 2021.0.9（Eureka + Gateway）、MyBatis-Plus 3.5.3.1、Druid、Spring Security + jjwt 0.12.6、Hutool、Knife4j、spring-kafka、SkyWalking toolkit、**Flyway 8.5.13**（表结构版本管理）。**未使用** Spring Cloud Alibaba / Redis |
| 执行引擎 | Node 18+、TypeScript 5.7（ESM）、Fastify 5、Playwright 1.56、`@midscene/web` 1.12.2、zod、js-yaml、kafkajs、pino、Vitest |
| 前端 | Vue 3.4 `<script setup>` + TS、Vite 5、Element Plus 2.5、Pinia 2、vue-router 4（hash 模式）、axios、ECharts 5、CodeMirror 6、Vitest |
| 插件 | Chrome MV3，原生 JS（ES5 风格），无构建；底层为 Midscene 官方扩展 1.92 构建产物 |
| 数据库 | MySQL 8.0，库名 **`uitest`** |

### 2.2 端口是硬约定

- **execute-service 必须在 3001**。`.env.example` 写的 `PORT=3000` 与前端冲突，源码默认值是 3001（`execute-service/src/config.ts`），禁止回退。
- 前端 `vite.config.ts` 开了 `strictPort`，就是把 3000 让给前端。
- 平台通过 `users.execute_service_url` → `projects.execute_service_url`（用户级优先于项目级）解析执行机地址，**不是全局配置**；两者都空则报"未配置执行机"。
- 服务器环境：`10.3.71.x`（部署流程见 `.codebuddy/skills/stp-deploy`）。

### 2.3 请求路由

- 前端 dev 代理：`/api`、`/execute`、`/reports` → `http://localhost:8080`（网关），不做 rewrite。
- 网关路由（`backend/gateway-service/src/main/resources/application.yml`）：
  - `/api/platform/**` → `lb://platform-service`
  - `/execute/**`、`/sse/**` → 直连执行机 `http://${EXECUTE_HOST}:${EXECUTE_PORT}`
  - `/v3/api-docs`、`/doc.html` 等 → platform-service
  - 若干 `/api/cases`、`/api/config` 等旧路径兼容路由
- 业务接口统一前缀 `/api/platform/**`；执行引擎接口直接 `/execute/**`。

### 2.4 关键环境变量

| 服务 | 变量 | 说明 |
|---|---|---|
| platform-service | `SPRING_DATASOURCE_USERNAME/PASSWORD` | 数据源账号 |
| | `JWT_SECRET` | 必填，≥32 字符，否则启动失败 |
| | `REPORT_UPLOAD_TOKEN` | 报告/缓存/脚本回传令牌，**必须与执行引擎一致** |
| | `KAFKA_BOOTSTRAP_SERVERS`、`OBSERVABILITY_KAFKA_ENABLED` | 接口报文采集 |
| | `SKYWALKING_GRAPHQL_URL` | 链路/日志查询 |
| | `SECURITY_COOKIE_SECURE` | HTTP 部署必须为 `false`，否则 Cookie 被浏览器丢弃 → 全部 403 |
| gateway-service | `GATEWAY_CORS_ALLOWED_ORIGINS`、`GATEWAY_CORS_ALLOWED_ORIGIN_PATTERNS` | 内网 IP 访问时须加入白名单，否则写接口 403 |
| execute-service | `PORT`(3001)、`QUEUE_TYPE`(memory)、`WORKER_CONCURRENCY`(3)、`EXECUTION_TIMEOUT_MS` | 执行参数，真相源 `src/config.ts`（zod 校验） |
| | `REPORT_UPLOAD_TOKEN` | 必填，缺失直接 `process.exit(1)` |
| | `MIDSCENE_MODEL_BASE_URL / API_KEY / NAME / FAMILY` | **执行引擎的大模型配置**，由 Midscene SDK 直接读环境变量 |
| | `PLATFORM_BASE_URL`、`PLATFORM_REPORT_UPLOAD_URL`、`PLATFORM_CALLBACK_URL` | 回调平台地址 |

> `execute-service/.env` 含真实 API Key，不要提交或外泄到文档/日志。`.env.example` 与 `config.ts` 已不同步（`REPORT_DIR` 实际为 `./midscene_run/report`）。

## 3. 代码架构

```
c:/stp-tty
├── backend/                         Maven 多模块（父 pom 在此）
│   ├── eureka-server/
│   ├── gateway-service/             WebFlux 栈；路由+CORS 全在 application.yml
│   └── platform-service/
│       └── src/main/java/com/smarttesting/platform/
│           ├── controller/   20 个 REST 入口（校验 + 响应）
│           ├── service/      28 个业务类（@Service 具体类，无接口层）
│           ├── mapper/        13 个 MyBatis-Plus Mapper + resources/mapper/*.xml
│           ├── entity/        13 个 @TableName 实体 + MyMetaObjectHandler（自动填充时间）
│           ├── model/         DTO（请求/响应对象）
│           ├── security/      SecurityConfig / JwtAuthenticationFilter / JwtUtil
│           ├── config/        请求日志、MyBatis、OpenAPI、校验异常处理
│           └── util/
│       └── src/main/resources/{application.yml, sql/(Flyway 脚本), sql-archive/(历史脚本), mapper/, logback-spring.xml}
│       └── src/test/           9 个 JUnit5 + Mockito 单测（不连库）
├── execute-service/
│   └── src/
│       ├── index.ts、config.ts
│       ├── api/               Fastify server、zod schemas、routes/{sync,async,status,cache,merge,local-file,health}
│       ├── core/              orchestrator → worker-pool → worker → yaml-runner / code-runner
│       ├── queue/             interface + memory-queue（默认）/ redis-queue（预留）
│       ├── progress/          progressBus + sse-manager + ws-manager
│       ├── store/             execution-store（纯内存 Map）
│       ├── reports/           manager（上传）、cleanup（cron 清理）、merge（合并报告）
│       ├── recorder/          code-recorder（录制 Playwright 脚本）、dump-collector
│       ├── observability/     network-observer、kafka、sw8
│       ├── models/、utils/
│   ├── tests/、test/          2 个 Vitest 单测
├── frontend/src/
│   ├── api/          axios.ts + 按领域分模块（auth/users/project/cases/plans/reports/config）
│   ├── stores/       Pinia setup-store（auth/project/cases/plans/reports/stats）
│   ├── router/       hash 路由 + 登录/角色守卫
│   ├── views/        13 个页面，均为 index.vue
│   ├── components/    layout / common / detail / yaml / code / charts
│   ├── composables/、utils/（含 2 个 *.test.ts）、types/
├── 测试用例可视化插件-v1.92/
│   ├── manifest.json、index.html（侧边栏主页 + 定制 DOM）
│   └── scripts/{auth.js, export-test-case.js, stp-file-steps.js}   手写定制层，其余为 Midscene 构建产物
├── openspec/         规范驱动变更目录（changes/、specs/、config.yaml）
├── docs/             部署运行文档、项目功能介绍、培训材料、PPT
├── start-platform.bat 一键启停全部服务
├── AI项目技能规则说明.md、README.md
└── .codebuddy/       skills / rules / agents（项目开发资产，勿删）
```

### 3.1 后端（platform-service）

**分层约定（以现有代码为准）**：`controller/`（校验 + 响应，禁业务逻辑）→ `service/`（**@Service 具体类 + @Resource 注入，无接口 + impl**）→ `mapper/`（extends `BaseMapper<T>`）→ `entity/`（`@TableName @Data`）；DTO 放 `model/`。

- 入参用 `@Valid` + `@NotBlank/@Size`；所有表带 `deleted` 逻辑删除字段，查询注意过滤；主键 `assign_id`。
- SQL 迁移：**由 Flyway 自动执行，禁止手工在数据库执行 DDL**。规则见下一节「3.1.1 数据库表结构变更（Flyway，强制）」。
- 免鉴权回调路径在 `security/SecurityConfig.java` 白名单里加，现有模式：`/api/platform/callback/**`、`/api/platform/internal/{reports,caches,scripts}/**`、`/api/platform/login-methods/*/cache-status`。

#### 3.1.1 数据库表结构变更（Flyway，强制）

**红线：任何建表 / 加列 / 改列 / 建索引，只能新增迁移脚本，禁止手工连库执行 DDL，禁止改已执行过的脚本。**

- 执行引擎：`spring.flyway`（`application.yml`），服务启动、DataSource 就绪后自动执行 `spring.flyway.locations=classpath:sql` 下未应用的脚本
- 三个目录，各司其职：

| 路径 | 说明 |
|---|---|
| `src/main/resources/sql/V1__init.sql` | 结构**基线**（30 张表快照，由 mysqldump 生成）。只读，勿改 |
| `src/main/resources/sql/V<yyyyMMdd>__<desc>.sql` | **新增变更唯一入口** |
| `src/main/resources/sql-archive/` | Flyway 接管前的 30 个历史脚本，仅作追溯，不参与执行（放在 `sql/` 之外，因为 classpath 扫描是递归的） |

- 命名：`V<yyyyMMdd>__<小写下划线描述>.sql`，版本号必须 **> 20261208**（当前最大版本）；同一天多个变更用 `V20261215.1__a.sql` / `V20261215.2__b.sql`——**Flyway 禁止同版本号多文件**，否则启动直接报 `Found more than one migration with version xxx`
- 接管策略：`baseline-on-migrate: true` + `baseline-version: 20261208`。已有库首次启动建 `flyway_schema_history` 并写入 BASELINE 记录，`<= 20261208` 的脚本全部视为已执行；空库则执行 `V1__init.sql` 一次建全量结构
- 脚本写法：建表用 `CREATE TABLE IF NOT EXISTS`；**禁止 `USE xxx;`**（换库部署会切错库）；**禁止 `SET @@SESSION.SQL_LOG_BIN` / `SET @@GLOBAL.GTID_PURGED`**（Flyway 在事务内执行，报 `Cannot modify @@session.sql_log_bin inside a transaction`）；UTF-8 **无 BOM**
- 改已执行脚本会导致 checksum 校验失败、服务启动报错。要修正就**新增**一个脚本
- 回滚也用前进式：新增反操作脚本（如 `V20261216__drop_xxx.sql`），不改历史
- 排障与状态核对（不绑定生命周期，手工调用）：

```powershell
cd backend/platform-service
mvn flyway:info     -Dflyway.url="jdbc:mysql://localhost:3306/uitest?useSSL=false" -Dflyway.user=root "-Dflyway.password=cib@1234"
mvn flyway:validate -Dflyway.url="jdbc:mysql://localhost:3306/uitest?useSSL=false" -Dflyway.user=root "-Dflyway.password=cib@1234"
```

- 部署时不再需要手工去服务器执行 SQL：jar / 镜像更新后启动即自动迁移。
- 完整说明见 `backend/platform-service/src/main/resources/sql/migration-guide.md`。

**Controller 速查**

| Controller | 基路径 | 要点 |
|---|---|---|
| `AuthController` | `/api/platform/auth` | 注册 + 可选项目、验证码、登录、`me`、个人设置、登出 |
| `UserController` | `/api/platform/users` | 用户 CRUD / 重置密码 / 分配项目（`@PreAuthorize("hasRole('SYSADMIN')")`）；`/me/password` 本人改密 |
| `ProjectController` | `/api/platform/projects` | 项目 CRUD；同名返回已存在项目并授权 |
| `CaseDirectoryController` | `/api/platform/case-directories` | 用例目录树 |
| `TestCaseController` | `/api/platform/cases` | 用例 CRUD、`nlp-to-actions`、`nlp-to-yaml/stream`（SSE）、`standardize-batch`、`/{id}/cache`、`/{id}/final-script` |
| `LoginMethodController` | `/api/platform/login-methods` | 登录方式 CRUD、`/{id}/cache-status`（执行机回调） |
| `ExecuteController` | `/api/platform/execute` | `cases/{id}`、`create-and-execute`、`debug`、`batch`、`/{executionId}/status` |
| `TestPlanController` | `/api/platform/plans` | 计划 CRUD、关联用例、`/{id}/execute` |
| `ReportController` | `/api/platform/reports` | 报告列表/内容/删除 |
| `ApiExchangeController` | `/api/platform/reports/...` | `api-exchanges`、`trace-topology`、`trace-logs` |
| `RootCauseAnalysisController` | `/api/platform/reports/{reportId}/root-cause-analysis` | GET、`stream`（SSE） |
| `AiConfigController` | `/api/platform/config` | AI 配置（全局单条） |
| `ExecutionCallbackController` | `/api/platform/callback` | `execution-result` |
| `InternalReportController` / `InternalCacheController` / `InternalScriptController` | `/api/platform/internal/...` | 执行机回传报告 / 缓存 / 录制脚本（`X-Report-Upload-Token` 校验） |
| `FaultSimulationController` | `/api/platform/fault-simulation` | 演示用故障注入 |

**关键服务**

- `YamlGeneratorService`：`YAML_SYSTEM_PROMPT` 统一流式/非流式 Prompt；调 LLM `/chat/completions` 把 NLP 转 Midscene YAML。
- `NlpStandardizationService`：口语步骤标准化为每行一步，动态步骤加 `[动态]` 标记；AI 不可用时降级为本地正则。
- `CaseExecutionService` → `ProjectExecutionSettingsService`（注入流量染色/Kafka 配置）→ `ExecuteServiceGateway`（`RestTemplate` 调 `/execute/async` 等）→ 写 `execution_record`。
- `ExecutionStatusSyncService`：每 10s 轮询 RUNNING 记录；执行机 404 时收敛为 FAILED 并补失败报告（引擎重启后内存态丢失的兜底）。与 `ExecutionCallbackController` 构成**双通道同步**，统一走 `ExecutionReportService.upsertSingleReport` 按 execution_id 幂等 upsert。
- `RootCauseAnalysisService`：取失败报告关联的 api_exchange + SkyWalking 日志，调 LLM 流式生成根因分析。
- `ApiExchangeKafkaConsumer`：消费 Kafka 报文事件写 `api_exchange`。

**数据表（13 张）**：`projects`、`test_cases`、`case_directories`、`test_plans`、`test_plan_cases`、`reports`、`execution_record`、`users`、`user_projects`、`ai_config`、`login_methods`、`api_exchange`、`root_cause_analysis`。

### 3.2 执行引擎（execute-service）

**执行链路**

```
POST /execute/{sync|async} → Orchestrator → store.save → queue.enqueue
  → WorkerPool（信号量限 WORKER_CONCURRENCY）→ Worker.execute（withTimeout）
  → executionMode: CODE → CodeRunner.run ｜ YAML → YamlRunner.run ｜ 默认 → YamlRunner.runNlp
  → ReportManager 上传报告 / 缓存 / 录制脚本 → 回调 PLATFORM_CALLBACK_URL
```

- 每次执行 `chromium.launch({ channel: 'chrome' })`，finally 关闭；**没有浏览器池**，依赖系统安装的 Chrome。
- 队列默认 `MemoryQueue`（FIFO，满 100 返回 429）；`RedisQueue` 为预留，ESM 下用 `require` 实际不可用。
- 执行记录在**纯内存 Map**（`store/execution-store.ts`），引擎重启即丢。
- 状态码语义：`GET /execute/:id/status` 404 = 记录不存在，500 = 引擎错误，平台据此区分处理。

**路由**：`GET /health`、`POST /execute/sync`、`POST /execute/async`、`GET /execute/:id/status`、`POST /execute/:id/cancel`、`GET /cache/:caseId`、`POST /execute/merge-reports`、`GET /local-file-text?path=`、`GET /sse/progress`、`GET /ws/progress`、`GET /docs`。

**请求字段四层同步（漏一层静默丢失）**

1. `models/test-case.ts` → `TestCaseInput`
2. `queue/interface.ts` → `QueueTask`
3. `core/orchestrator.ts` → 两处 enqueue 透传
4. `core/worker.ts` → 解构后传给 runner

当前字段：`id`、`name`、`nlp`（所有模式都必填非空）、`yamlScript`、`timeout`、`headless`、`cacheContent`、`executionMode`(NLP|YAML|CODE)、`script`、`screenshotMode`(ERROR|ALL)、`trafficTaggingEnabled`、`kafkaConfig`、`loginMethod`、`targetUrl`。

**YAML 脚本**：`web:`（url/viewport/cookie/networkIdle）+ `agent:`（generateReport 等）由 runner 消化，`tasks[]` 交给 Midscene `agent.runYaml()`。flow 动作即 Midscene 动作（`aiTap/aiInput/aiAssert/aiWaitFor/aiHover/aiScroll/aiKeyboardPress/aiQuery/sleep/...`）；引擎自定义的 `uploadFile/downloadFile/assertFile` 由 runner 分段用原生 Playwright 处理。`cacheable: false` 表示该步不读写 Midscene 缓存。

**代码风格**：ESM，相对导入必须带 `.js` 后缀；配置用 zod 校验集中在 `config.ts`。

### 3.3 前端（frontend）

- 全部 `<script setup lang="ts">` + `<style lang="scss" scoped>`；Element Plus 全量注册（图标也全局注册，模板直接用）。
- `api/*.ts` 只做 request 薄封装（`baseURL: '/api'`），`stores/*.ts` 调 api；Pinia 全部 setup 写法；公共组件按目录分组的 `index.ts` 桶导出。
- 登录态依赖 **Cookie `token`**（HttpOnly），axios 不手动带 Authorization；`authStore.init()` 调 `/auth/me` 恢复会话。
- SSE（NLP 转 YAML、根因分析）不走 axios，用原生 `fetch`。
- 侧边栏菜单在 `components/layout/MainLayout.vue` **手写硬编码**，不是由路由表生成；新增页面需同时改 `router/index.ts` 和 `MainLayout.vue`。
- **`views/cases/index.vue` 是压缩单行文件（全文 3 行）**：只允许 `replace_in_file` 精准替换，禁止整文件格式化重排。

**页面**：`/home` 首页看板、`/create` 创建测试、`/cases` 用例管理、`/detail/:id` 用例详情、`/plans` 测试计划、`/reports` 报告中心、`/fault-simulation` 故障模拟、`/plugins` 插件中心、`/profile` 个人设置、`/project-settings` 项目设置、`/config` 参数配置（sysadmin）、`/users` 用户管理（sysadmin）、`/login`。

### 3.4 Chrome 插件

- 手写定制层只有 `manifest.json`、`index.html`、`scripts/auth.js`（平台 API + Bearer token，挂 `window.MidsceneAuth`）、`scripts/export-test-case.js`（登录 → 选项目 → 步骤日志 → 导出弹窗 → 推送平台）、`scripts/stp-file-steps.js`（文件断言，直连执行机 `/local-file-text`）。
- `static/js/*.js`、`worker.js`、`htmlElement*.js`、`recorder-*.js` 等是 Midscene 构建产物，**勿手改**；确需改时写临时 patch 脚本做唯一字符串替换 + `node --check`，用完即删。
- 风格：原生 JS（`var`/`function`），`window` 全局挂载，无构建。
- 导出用例走 `POST /api/platform/execute/create-and-execute`（建用例并执行）。

## 4. 核心业务语义（改动时保持一致）

**三种执行模式**（`test_cases.execution_mode`）

| 模式 | 入口 | 说明 |
|---|---|---|
| NLP | `YamlRunner.runNlp` | 按行逐句 `agent.aiAct`，每行前推 `step_progress` |
| YAML | `YamlRunner.run` | `agent.runYaml(tasks)`，一次规划执行 |
| CODE | `CodeRunner.run` | 回放录制的 Playwright TS 脚本（`new Function` 注入受限 `stp` 上下文）；selector 逐条尝试，全失败则 Midscene AI 兜底（`aiFallback`）；要求 `scriptStatus=RECORDED` |

**登录方式**（`login_methods`）：三类型 `none / cas / local`，按项目复用；免登录也要目标网址。

- `loginMethod.type !== 'none'` 时先跑登录阶段：独立缓存 id `login_{methodId}`、`generateReport: false`、**同一 page** 继续业务步骤、成功后回调平台 `cache-status` 置 `cached`。登录字段变更会自动重置为 `uncached`；被用例引用禁止删除。
- 登录 YAML 模板：账号 → 密码 → `stepsNlp` 每行一步 → 点击登录 → 末尾 `aiWaitFor 登录已完成`。
- 业务 YAML 的 `web.url` 与登录页相同（规范化比较）时跳过重复导航，防跳回登录页。
- 平台执行已有用例时注入 `loginMethod` + `targetUrl`；YAML 模式会剔除「登录」task 防重复登录。

**NLP 合并/剥离**：生成脚本或调试时把登录 NLP（`打开{url}，输入登录名{x}，密码{y}，{补充步骤}`）拼在业务 NLP 前；确认回写时**剥离登录前缀**保持用例纯度。

**缓存机制**：完全委托 Midscene 的 `cache: { id }`。执行前把平台下发的 `cacheContent` 写入 `midscene_run/cache/{caseId}.cache.yaml`，命中回放坐标、未命中走 AI；执行后 Worker 把缓存 `PUT /api/platform/internal/caches/{caseId}` 回写 `test_cases.cache_content`。`[动态]` 标记、验证码、日期、随机数等步骤一律 `cacheable: false`。

**录制脚本回写**：NLP/YAML 首次执行成功后 `CodeRecorder` 从 Midscene 缓存 + DOM dump 反查 selector 生成 Playwright 脚本，`PUT /internal/scripts/{caseId}?executionId=`；后端用 `dispatched_content_hash` 对比用例当前哈希做 **STALE 竞态保护**（不一致返回 409）。

**Prompt 规则**：`YamlGeneratorService.YAML_SYSTEM_PROMPT` 统一两处（流式/非流式）；登录步骤独立 `name: 登录` task。

**可观测**：项目级开关 `trafficTaggingEnabled`（注入 SkyWalking `sw8` 染色头 + `x-test-execution-id`）、`apiExchangeKafkaEnabled`（fetch/xhr 报文发 Kafka → 平台落 `api_exchange`）、`skywalkingGraphqlUrl`（trace 拓扑/日志 → AI 根因分析）。

## 5. 功能特性

- **自然语言生成用例**：输入 NLP → AI 拆解为步骤（`nlp-to-actions`）→ 流式生成 Midscene YAML（SSE）→ CodeMirror 编辑器 / 表单编辑；`final-script` 预览即执行所见。
- **用例管理**：目录树分组、CRUD、批量删除、存量用例 AI 标准化、查看缓存；用例详情页（脚本面板 / 元信息 / 缓存弹窗）。
- **执行**：单条执行、创建即执行、调试执行（不落库）、批量执行（进度弹窗 + 合并报告）、测试计划串行/批量执行、SSE/WebSocket 进度推送、状态轮询。
- **登录方式资产化**：按项目复用登录账号，登录缓存随平台下发/回传，缓存状态可视化。
- **报告中心**：Midscene 原生 HTML 报告、批量合并报告、接口请求记录、trace 拓扑与日志、AI 根因分析（流式）。
- **可观测诊断**：Kafka 报文采集、SkyWalking 链路染色、故障模拟（主键冲突 / NPE / JSON 解析失败）用于验证根因分析链路。
- **数据看板**：首页统计卡 + ECharts 柱状/折线/成功率图；**统计在前端客户端计算**，后端无统计接口。
- **AI 配置**：全局单条 `ai_config`（baseUrl / apiKey / modelName / modelFamily / browserHeadless / codeScreenshotMode），仅用于平台的 NLP 生成与根因分析。
- **用户与权限**：JWT（24h）+ BCrypt、角色 `sysadmin / general`、项目级授权（`user_projects`）、自助注册 + 图形验证码、用户级执行机地址。
- **Chrome 插件**：登录认证 → 选项目/目录 → Midscene Playground 自然语言逐步执行 → 勾选步骤（失败步骤默认排除）→ 一键导出到平台。

## 6. 开发与验证命令

```powershell
# 后端（JDK 11 强制，系统默认可能是 17）
cd backend; $env:JAVA_HOME = $env:JAVA_HOME_11; mvn -q -pl platform-service -am compile -DskipTests
# 执行引擎
cd execute-service; npx tsc                 # 类型检查
cd execute-service; npm run dev              # tsx watch 热加载
cd execute-service; npm test                # vitest
# 前端
cd frontend; npm run dev                     # :3000
cd frontend; npm test                        # vitest
# 直连执行引擎冒烟
POST http://localhost:3001/execute/async
# 一键启停全部服务（内置 JAVA_HOME、DB 初始化、按序启动）
.\start-platform.bat          # 启动
.\start-platform.bat stop     # 停止
```

- 接口文档：`http://localhost:8081/doc.html`（默认关闭，`SPRINGDOC_ENABLED/KNIFE4J_ENABLED` 开启）。
- 前端无 lint 脚本，改动文件用 IDE 诊断校验零错误。
- Windows 排障顺序：端口监听 → `logs/` → DB 数据 → 直连 `:3001/execute/async` 隔离引擎 → 再怀疑代码。
- PowerShell 调含中文 JSON 的接口，body 用 `[System.Text.Encoding]::UTF8.GetBytes($json)`。
- `.bat` 文件必须保持 GBK 编码。

## 7. AI 协作规范（摘要，细则见 `.codebuddy/rules`）

- **变更纳管**：功能级修改在 `openspec/changes/<change-name>/` 下建 `proposal.md`、`design.md`、`tasks.md`（checkbox 是进度唯一事实源）、`specs/<capability>/spec.md`、`verification/{test-cases,evidence,report}.md`；纯 bug 修复与文档调整可直接改。
- **完成定义（用户已明确，覆盖 `.codebuddy/rules` 中的全流程验收要求）**：**不需要 AI 做端到端验证**，只需完成功能开发 + 编译通过 + 基础单元测试即可。具体为：后端 `mvn compile` 通过 + 执行引擎 `tsc` 通过 + 前端改动文件零诊断错误 + 覆盖改动的基础单元测试通过；**不要求** AI 启动服务做 API 实测、直连执行机冒烟、端到端链路验收或派 e2e-verifier（如需这些验证，由用户明确要求后再做）。
- **单测**：纯函数 / 复杂分支 / bug 修复走 red-green；后端 JUnit5 + Mockito（Mock Mapper 不连库），引擎与前端 Vitest。
- **最小影响**：优先 `replace_in_file` 精准编辑，参照同目录同类文件的模式，不为单点需求引入新框架/依赖/目录层级。
- **Git 红线**：未经用户明确要求不 `commit`；禁止 `amend`、`push --force`、`reset --hard`；不提交 `logs/`、`.env`、`node_modules`、运行态数据。
- **提交信息**：`<type>(<scope>): <中文摘要>`，scope 取 `platform / frontend / executor / plugin / rules / spec`。
- **部署清单**：改 `backend/**/*.java` 需重新打包 platform-service jar；改 `sql/V*.sql` 随 jar/镜像发布、**服务启动时 Flyway 自动执行**（无需手工去服务器跑 SQL）；改 `frontend/src` 需 build dist；改 `execute-service/src` 需 build dist，**并必须评估是否需要重新构建并发布执行镜像**（见下条）；改插件需重新加载。本地改动不会自动同步到服务器。

### 7.1 执行端改动与执行镜像（强制评估）

- **任何 `execute-service/**` 的代码逻辑修改（尤其是 `src/**`、`Dockerfile`、`package.json`、依赖锁文件、执行/回调/作业协议、环境变量、容器内行为）完成后，必须主动评估是否需要修改/重新构建执行镜像，不能只做 `npm run build` 就结束。**
- 平台节点（纳管执行节点）执行作业时使用的是 `execute-service/Dockerfile` 构建并发布到平台的**引擎镜像**，节点不会读取本地 `execute-service/dist`，也不会读取开发机代码；本地 `npm run build` 只对本地执行机（`LOCAL` 链路）生效。
- 只要改动会影响平台节点容器内运行（例如报告/进度/回调协议、执行模式、作业模式 `job-main.ts` / `job/runner.ts`、串行/并行调度、登录/缓存/模型、文件步骤、依赖或构建配置），就必须：
  1. 用新标签重新构建执行镜像：`cd execute-service && docker build --build-arg BASE_IMAGE=<执行基础镜像>:<基础版本> -t <镜像地址>:<新版本> .`（基础镜像由 `Dockerfile.base` 构建，仅首次或基础环境/Chrome/npm 依赖变化时重建；内网按 `docs/执行节点纳管-部署与使用说明.md` 传入构建参数）；
  2. 将镜像推送到制品库或分发/导入到执行节点；
  3. 在平台「执行节点」页（或 `POST /api/platform/nodes/engine-images`）发布该新镜像版本，节点会在心跳后拉取并领取新版本作业；
  4. 同时在本地构建 `execute-service` dist（`npm run build`）供本地执行机使用。
- 仅修改与运行时无关的纯文档、注释或测试且不影响 `dist`/镜像内产物时，可不重建镜像，但必须在交付说明中明确说明“评估结论：无需修改执行镜像”及理由。
- 交付说明中必须写明执行镜像评估结论（需要/不需要、新版本号与构建发布步骤/镜像分发方式），不能省略。

## 8. openspec 现状

- `openspec/specs/` 为空，能力规格散落在各 `changes/<name>/specs/` 下；`openspec/config.yaml` 只是空模板。
- 已落地（tasks 全勾或接近全勾）：`backend-microservices-migration`、`playwright-code-execution`、`report-module-refactoring`、`batch-execution-merge-report`、`login-method-reuse`、`login-captcha`、`case-final-script-preview`、`public-user-registration`、`plugin-*` 系列等。
- **已归档**：`changes/archive/2026-05-20-execute-and-save`、`2026-05-20-execution-status-sync`。
- **设计中、代码未落地**（tasks 0 勾选，仓库内无对应代码）：执行节点纳管三步 `engine-job-mode` → `execution-model-config` → `login-cache-carry` → `node-agent` / `managed-node-scheduling`（目标：执行机容器化、平台统一派发、多节点调度）。另有 `auto-assign-project-owner`（draft）、`plan-execution`、`user-authentication-rbac` 勾选未更新但功能已存在。

## 9. 已知问题与文档偏差（改动前须知）

| 项 | 现状 | 位置 |
|---|---|---|
| **登录未校验密码** | 密码比对代码被注释，仅凭用户名 + 状态即可登录 | `service/AuthService.java:59-62` |
| 回调无令牌 | `/api/platform/callback/**`、`login-methods/*/cache-status` 仅靠白名单，无 token 校验 | `security/SecurityConfig.java` |
| 执行机本地文件接口无鉴权 | `GET /local-file-text?path=` 可读任意绝对路径 | `execute-service/src/api/routes/local-file.ts` |
| 取消执行实际无效 | `CancelManager.register` 从未被调用，`isCancelled` 恒 false；超时也不终止浏览器 | `execute-service/src/core/` |
| 权限校验缺口 | `ExecuteController` / `LoginMethodController` / `CaseDirectoryController` 未见项目权限校验 | `controller/` |
| Redis 队列不可用 | ESM 工程中用 `require('ioredis')` | `queue/redis-queue.ts` |
| 死代码 / 死路由 | `core/yaml-validator.ts` 无引用；网关 `/api/update-and-execute` 无对应 Controller | — |
| README 过时 | `docker/` 顶层目录、`restart-backend.bat`、`/reports/{id}` 路由不存在；"Service 必须接口 + 实现"、"禁止返回 Entity" 与现状不符；Redis 后端未用 | `README.md` |
| 配置文档过时 | `.env.example`（PORT、REPORT_DIR）、`openspec.yaml`（`backend/engine-service` 等路径） | — |
| 编码问题 | `platform-service` `application.yml` 部分中文注释乱码 | — |
| 菜单硬编码 | 新增页面要同时改路由表和 `MainLayout.vue` | `frontend/src/components/layout/MainLayout.vue` |
| 前端循环依赖 | `axios.ts` ↔ `router` ↔ `stores/auth.ts`，靠运行时延迟访问规避 | `frontend/src/` |
| 测试目录不统一 | 引擎单测分散在 `tests/` 与 `test/`，且不在 `tsc` 范围内 | `execute-service/` |

修复上述任一问题时按 bug 修复流程先写复现测试，且不要在未告知用户的情况下顺手改动无关项。
