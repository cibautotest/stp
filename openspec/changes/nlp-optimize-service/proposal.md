# Proposal: nlp-optimize-service

## 为什么改

依据 `improvement/AI_para_imp.md`：用户输入的自然语言步骤常出现"多个操作混在一句、操作对象不明确、参数与步骤关联不清"，且原有的 AI 参数化与步骤标准化是两套互不相干的入口，用户要分别操作。需要一个统一的「AI 优化」能力：模型只负责把步骤改写清楚，参数化、占位符保护、动态标记、质量校验由程序保证，三个入口共用同一套 Prompt 与输出协议。

## 改什么

- 新增统一服务 `NlpOptimizeService` + 接口 `POST /api/platform/nlp/optimize`，支持两种模式：
  - `full`：步骤优化 + 参数化（创建页「AI 优化」、详情页「AI 优化」）
  - `rewrite`：仅步骤优化（创建页「创建」）
- 输出结构化步骤（操作类型 / 目标 / 指令 / 参数 / 分段 / 状态 / 问题），供前端渲染步骤气泡与参数高亮；同时给出"一步一行"的 `nlp` 文本作为落库内容
- 创建用例时支持请求侧标记 `nlpOptimized=true`：已优化的步骤不再被二次标准化（此前创建接口会无条件再跑一次 `standardize`，改写用户已确认的步骤）
- 既有 AI 参数化能力不删除、不重写，`full` 模式直接复用 `NlpParameterizationService.propose / apply`

## 影响范围

- 后端 `platform-service`：新增 4 个类 + 3 个测试类；`ParameterizationAiClient.complete` 增加带超时的重载（原两参方法行为不变）；`TestCase` 增加瞬态字段；`TestCaseController.create` 增加一个分支
- 无数据库迁移，无引擎改动，落库的 `nlp` 仍是"一步一行 + `${}` 占位符"的既有格式
- **前端本变更未接入**：步骤气泡组件、三个入口的调用在 `create-page-simplify` / 详情页变更中承接（见 tasks.md）

## 不做什么

- 不新增一套参数化系统，不改参数运行时替换逻辑
- 不做"优化失败时拿未优化内容当成功"的降级：模型不可用或输出不可解析直接 503
- 优化结果只是文本层面的结构化，不代表页面定位准确或脚本已执行成功
