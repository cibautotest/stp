# 任务清单：nlp-ai-parameterization

> 进度追踪唯一事实源：实施过程中实时勾选 [x]
> 编译命令：后端 `cd backend; $env:JAVA_HOME="C:\Program Files\Java\jdk-11.0.32"; mvn -q -pl platform-service -am compile -DskipTests`；前端改动文件 `read_lints` 零错误。

## 1. 后端：候选计算

- [x] 1.1 新增 `model/ParameterizeProposeRequest / ParameterizeApplyRequest / ParameterizeSelection` 与候选对象；先写 JUnit `NlpParameterizationServiceTest`（red）：精确匹配规则（长度 < 3 不参与 / 字母数字边界 / 大小写敏感 / 占位符与转义区域不匹配 / 同值多变量 disambiguate / 重叠取最长 / baseUrl 并入）
- [x] 1.2 新增 `service/NlpParameterizationService`：`findOccurrences(text, needle, kind)`（propose 与 apply 共用）、`exactMatches`、`linePreview`；实现到 green
- [x] 1.3 新增 `service/ParameterizationAiClient`（`ai_config` + Hutool 非流式调用，`temperature 0`，`timeout 30s`）；prompt 常量：只带变量名 + 描述，值仅对已精确出现的变量附带；输出映射清单 JSON
- [x] 1.4 `propose(nlp, env)`：本地精确匹配 + AI 语义补充 + 校验（未知变量 / 不在原文 / 与精确重叠 / 等于变量值 丢弃；disambiguate 选候选 / 兜底）；AI 异常降级 `aiSkipped`；先补 JUnit（red）再实现（green）
- [x] 1.5 `apply(nlp, yaml, selections)` 纯函数：仅勾选处替换、YAML 同步套用、无勾选逐字节一致、序号与 propose 对齐；先补 JUnit（red）再实现

## 2. 后端：接口

- [x] 2.1 新增 `controller/ParameterizationController`（`/api/platform/parameterize/propose|apply`）：项目不存在 404、环境不属于项目 400；JUnit `ParameterizationControllerTest` 覆盖 404 / 400 / 200 透传
- [x] 2.2 `mvn -q -pl platform-service -am compile -DskipTests` 与 `mvn -q -pl platform-service -am test` 退出码 0

## 3. 前端

- [x] 3.1 新增 `api/parameterization.ts`（`proposeParameterization / applyParameterization`，类型）并在 `api/index.ts` 桶导出
- [x] 3.2 新增 `utils/parameterize.ts#groupProposals`（按变量分组、semantic 排最后、默认勾选 = kind ≠ semantic）；先写 Vitest（red）再实现
- [x] 3.3 新增 `components/common/ParameterizeDialog.vue`：加载调 propose；按变量分组、每处出现一个勾选、行对照；aiSkipped 黄条；空状态；应用调 apply 后 emit `apply({nlp, yaml, yamlReplaced})`
- [x] 3.4 创建页按钮组与详情页描述区底部接入「AI 参数化」（未选环境禁用 + tooltip）；应用后写回 NLP 与 YAML（创建页 `nlpInstruction + yamlContent + loadFromYaml`；详情页 `nlpText + yamlContent`）
- [x] 3.5 前端改动文件 `read_lints` 零错误、`npx vitest run` 通过、`npm run build` 退出码 0

## 4. 验证资产

- [x] 4.1 API 实测（登录 → propose → apply）响应摘要、编译退出码、单测数记入 `verification/evidence.md`
- [x] 4.2 `verification/test-cases.md` 用例清单（单测覆盖点 + 端到端项，标注执行方）；`verification/report.md` 结论与未验证项
- [x] 4.3 交付说明列出部署清单（platform-service jar、前端 dist；无 SQL、无引擎）

## 5. 过程流式可见（2026-12-01 第二次 grill 会话：等待久、页面转圈）

> 设计见 `design.md` D10。决策：SSE 流式（A）；精确匹配立即显示可勾选（B-1）；思考过程 + AI 原始结果与校验结论全透明（C）；"停止 AI" 按钮 + 关弹窗中断（D-1）；AI 超时 120s（D-2）。

- [x] 5.1 后端 `applyAi` 改为返回 `List<Verdict>`（采纳/丢弃 + 原因），`buildPrompt` 同时返回发给 AI 的变量清单；先补 JUnit `Streaming`（red：方法未实现编译失败）再实现
- [x] 5.2 后端 `NlpParameterizationService.proposeStreaming(nlp, env, Sink)`：事件 `exact → variables → reasoning* → ai`，`exact` 发送列表副本、不依赖 AI；AI 失败 `ai` 事件带 `error` 且精确匹配保留；无变量不调 AI
- [x] 5.3 后端 `ParameterizationAiClient.stream`（HttpURLConnection，`stream:true`，readTimeout 120s，非 2xx 记录上游响应体）
- [x] 5.4 后端 `POST /parameterize/stream`（SseEmitter + 10s 心跳，项目不存在 404，环境非法在流内 `error`）；`ParameterizationControllerTest.Stream` 2 例；全量 160 例通过
- [x] 5.5 前端 `api/parameterization.ts#streamParameterization`（fetch SSE 解析 + AbortSignal）；`utils/parameterize.ts#buildProcessSteps / elapsedSeconds`（先写 Vitest 4 例 red 再实现）
- [x] 5.6 前端 `ParameterizeDialog.vue` 重构：过程面板（阶段时间线 + 已等待秒数 + 变量标签 + 思考原文滚动 + 映射校验表）、精确匹配到达即可勾选/应用、"停止 AI"、关弹窗中断；`read_lints` 0、`vue-tsc` 58（基线）、Vitest 63 例、`npm run build` 退出码 0
- [x] 5.7 SSE 实测（18181 临时实例 + `curl -N`）：真实模型 81 秒完整事件序列；据此收紧 prompt（字段标签不映射）；证据见 `verification/evidence.md` 第五节
