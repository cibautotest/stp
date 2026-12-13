# 验收报告：nlp-optimize-workbench

**结论：核心链路通过（后端流式编排 + 变量候选 + 前端替换模型 + 构建），浏览器端三栏交互未验证（环境限制）。**

## 通过项

1. **后端流式端点可用**：`POST /api/platform/nlp/optimize/stream` 按设计顺序推送 `started → stage(exact) → stage(rewrite) → reasoning* → steps → stage(parameterize) → parameterize → complete`，10s 心跳与 `error` 事件通道均已实测。
2. **最重要的一条红线成立**：流式路径**不自动替换变量**——`steps` 里的取值是原文，`appliedParameters` 为空；参数候选单独以 `parameterize` / `complete.proposal` 返回，且是对**优化后文本**重新扫描的结果（验证了行号错位修复）。
3. **等待体感拆解有效**：`stage(exact)` 在 25ms 返回 2 条候选，而模型改写耗时约 34.5s；用户不再面对空白等待。
4. **采纳统计未断链**：`complete.optimizeId = 2132030427136606210`，前端 `apply / discard` 上报路径保持原样。
5. **同步接口向后兼容**：`/nlp/optimize` 的 `full`（自动参数化）/ `rewrite` 语义与单测均未变，创建时的 rewrite 前置优化照常工作。
6. **前端替换模型确定可复现**：10 条单测覆盖单项生效、值长度降序、已是占位符不动、边界规则、三项撤销入口、同值换绑。

## 未验证项（交付时需说明）

| 项 | 原因 | 风险 |
|---|---|---|
| 三栏 UI 实际渲染与交互（D1–D5） | 本机 8080/8081 由 Docker/WSL 承载，未替换为新代码，:3000 未运行；无法在不重启容器的情况下做浏览器验证 | 中：模板/交互错误只能在上线前由 `npm run dev` 人工点一遍确认 |
| 网关/前端 SSE 透传（经 8080、Vite 代理） | 同上 | 低：与既有三条 SSE 接口（`nlp-to-yaml/stream`、`root-cause-analysis/stream`、`parameterize/stream`）走同一条代理路径，已有线上使用 |
| Vite dev 下 EventSource/fetch 流的浏览器兼容 | 同上 | 低：消费方为 `fetch + ReadableStream`，与现有 `streamNlpToYaml` 同一实现范式 |

## 建议的下一步验证（部署后）

1. `start-platform.bat` 全量启动 → 登录 → 创建测试页输入含环境变量取值的 3~5 行 NLP → 点「AI 优化」：确认左栏出字、阶段耗时递增、中栏出精确候选。
2. 中栏打开一个开关 → 右栏立即变 `${变量}`；点「撤销上一步」回退；点「全部撤销」回到模型原始文本。
3. 点「应用」→ 描述草稿更新；返回上一页再进，确认气泡仍在（`saveCaseSteps`）。
4. 首页「AI 优化采纳率」看板数值随 apply/discard 变化。

## 验证过程中的环境坑（已处理）

为做 API 实测在 8091 起了第二个 platform-service 实例，该实例**自动注册到了 Eureka**（`application.yml` 默认 `eureka.client.register-with-eureka=true`），
网关随后把约 1/3 的请求轮询到已停止的 8091，表现为"莫名其妙的偶发 500"。

处置：`DELETE http://localhost:8761/eureka/apps/PLATFORM-SERVICE/LAPTOP-23DH4DJE:platform-service:8091`，
等网关注册表缓存刷新（约 30s）后 `curl /api/platform/auth/me` 连续 9 次全部 403（正常鉴权拒绝），确认恢复。

**后续规则**：起临时验证实例必须带 `--eureka.client.register-with-eureka=false --eureka.client.fetch-registry=false`。

## 已知设计取舍

- 替换生效期间右栏不可编辑（编辑会把 `${变量}` 写进基线）。要改步骤先「全部撤销」，或应用后在页面的普通气泡编辑器里改。
- 「全部生效」包含 AI 推测项（用户明确要求），风险由卡片上的 `AI 推测` 标签提示。
- AI 语义补充（「AI 深度识别」）需要先选执行环境，因为它要拿环境变量表做语义映射。
