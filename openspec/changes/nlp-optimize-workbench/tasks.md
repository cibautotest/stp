# Tasks: nlp-optimize-workbench

## 后端

- [x] 1.1 `NlpParameterizationService` 新增 `localPropose(nlp, vars)`（只做本地精确匹配，不调模型）
- [x] 1.2 `NlpOptimizeService` 抽出 `optimizeInternal` 的等价实现（`prepare` / `fetchContent` / `build`），同步 `optimize()` 委托它，行为不变
- [x] 1.3 `NlpOptimizeService` 新增 `optimizeStreaming(...)` + `StreamSink` + `StreamResult`：推 `stage/reasoning/steps/parameterize`，跳过自动参数化
- [x] 1.4 `NlpOptimizeController` 新增 `POST /optimize/stream`（SseEmitter + 10s 心跳 + `complete` 带 `optimizeId`）
- [x] 1.5 `ParameterizationController` 新增 `POST /propose/local`（换环境后重扫用）
- [x] 1.6 JUnit：事件顺序 + 「流式不自动参数化」+ 候选扫描优化后文本 + `localPropose` 命中 + 同步 full 兼容（`NlpOptimizeStreamingTest` 6 条）

## 前端

- [x] 2.1 `utils/sseStream.ts`：带事件名的 SSE 解析（`event:` / `data:` / 心跳 / 多行 data）
- [x] 2.2 `utils/optimizeReplacement.ts`：`baseNlp + enabled[]` 重算、值长度降序、单项 / 全部撤销（纯函数）
- [x] 2.3 `api/nlp.ts` 新增 `streamOptimize` / `streamParameterize` / `proposeParameterizationLocal` 与参数化类型
- [x] 2.4 `components/common/NlpOptimizeWorkbench.vue`：三栏布局 + 左栏阶段进度与 reasoning + 中栏候选卡与「全部生效」+ 右栏步骤与撤销 + 应用/放弃
- [x] 2.5 `views/create/index.vue`：AI 优化改开工作台，应用后写回描述草稿
- [x] 2.6 `views/detail/index.vue`：改用工作台，删除 `NlpOptimizeDialog.vue` 引用与文件
- [x] 2.7 Vitest：替换重算与撤销（10 条）、SSE 解析（5 条）

## 步骤拆分回归修复（第二轮）

- [x] 4.1 user prompt 明确 `sourceIndex` 语义（原始行号；一行拆多步时同一行号；steps 可多于原始行数）
- [x] 4.2 `build`：单行输入时把编号异常的步骤归到该行；多行仍丢弃并 `log.warn`
- [x] 4.3 `buildStepsFromRaw`：空指令只丢该步，不再整行回退；formFill/上传/编号异常改 `log.warn`
- [x] 4.4 前端右栏对 `manual_review` 步骤显示提示条（回退原因可见）
- [x] 4.5 单测 A7/A8/A9；API 实测单行长段落 → 6 步全 `optimized`
- [x] 4.6 `FormFillInstruction.normalizeLenient`：字段名结尾界面名词（`输入框`/`下拉框`…）不再误判为动作词；取值塞入下一个动作时仍拒绝
- [x] 4.7 真实案例回归：用户整段描述（含 `用例编号输入框` 等字段名）实测拆成 6 步全 `optimized`

## 验证与交付

- [x] 3.1 `mvn -q -pl platform-service -am compile -DskipTests` 通过（EXIT=0）
- [x] 3.2 全量后端单测 317 条通过；前端 Vitest 252 条通过
- [x] 3.3 `npm run type-check` 零错误、`npm run build` 通过、改动文件 `read_lints` 零诊断
- [x] 3.4 PowerShell 实测 `POST /api/platform/nlp/optimize/stream`，事件序列完整、取值未被替换、`optimizeId` 非空
- [ ] 3.5 浏览器端三栏交互端到端验证（本机 8080/8081 由 Docker 承载，未替换新代码；见 `verification/report.md` 未验证项）
- [x] 3.6 `verification/test-cases.md` / `evidence.md` / `report.md` 归档
