# Tasks: js-form-batch-fill

## 执行引擎

- [x] 1. `core/form-fill.ts`：步骤描述 / YAML 解析、`pickCandidate` / `pickRadio` / `pickOption`、`runFormFill`（识别 → Playwright 原生操作 → 读状态校验，先填完唯一匹配项再统一报告待确认）
- [x] 2. `core/yaml-runner.ts`：`isCustomStep` 统一识别自定义步骤；YAML 模式 `formFill` 分支与分段执行；NLP 模式 `tryFormFillLine`
- [x] 3. 单测 `tests/form-fill.test.ts` 24 例（红 → 绿）：纯逻辑 14 例 + 真实 Chrome 8 例（五类字段、歧义 / 不存在 / 禁用、选项缺失、先填后报、异步渲染、受控输入、组件库隐藏 input）+ 接入 4 例（P8 复审后增至 32 例，见第 25 项）

## 后端

- [x] 4. `util/FormFillInstruction`：解析 / 格式化 / 识别（兼容程序加的【动态】前缀）、宽松解析 `normalizeLenient`；单测 6 例（P8 复审后 7 例）
- [x] 5. `NlpOptimizeResult`：`Step.actions`、`FormFillAction`
- [x] 6. `NlpOptimizeService`：`formFill` 进方法白名单、`form` 操作类型、提示词规则 11、`批量填写：` 行透传、不合规回退、写法不标准时规范化、`actions` 按最终指令解析；单测 +7（红 → 绿）
- [x] 7. `YamlGeneratorService.YAML_SYSTEM_PROMPT`：`批量填写：` 行转 `formFill` 动作
- [x] 8. 接口 JSON 序列化单测（`NlpOptimizeControllerTest` +1）

## 前端

- [x] 9. `api/nlp.ts`：`NlpFormFillAction`、`NlpOptimizeStep.actions`
- [x] 10. `utils/stepBubbles.ts`：`parseFormFill` / `formFillRows` / `METHOD_LABELS`，`nlpToSteps` / `resultToSteps` 识别 formFill；单测 +6（红 → 绿）
- [x] 11. `StepBubbles.vue`：formFill 标签、字段行、格式提示；编辑后按格式更新气泡类型

## 验证

- [x] 12. 执行引擎 `tsc` 通过；全量单测 105 例通过（`tests/logger.test.ts` 4 例为既有失败，与本次无关，见 `verification/report.md`）
- [x] 13. 后端全量单测 0 失败
- [x] 14. 前端 `vue-tsc --noEmit` 通过、`read_lints` 零错误、全量单测通过
- [x] 15. 引擎冒烟：直连 `/execute/async` 跑 NLP 单行 / 待确认 / NLP 多行 / YAML 模式，页面实际状态由探针服务回传（`verification/evidence.md`）
- [x] 16. 前端实测：创建页"AI 优化"气泡展示 formFill（优化接口模拟响应），截图 `verification/screenshots/formfill-bubbles.jpg`
- [x] 17. 平台真实接口 `POST /api/platform/nlp/optimize`：本地 platform 重启后实测通过（透传路径 + 真实模型路径）
- [x] 18. 真实模型自动合并多字段为 formFill：模型配置恢复可用后实测通过；发现模型会漏写方括号，已加程序规范化（见 design §4）
- [ ] 20. 插件侧复用 `formFill` 任务定义（按约定本期不做）
- [ ] 21. 服务器部署（执行引擎 dist + platform jar + 前端 dist）

## P8 多代理复审与修复

- [x] 22. 引擎：取消勾选后读不到控件状态不再算成功；逗号分隔的多个字段直接判不合规（不再误吞）；识别带【动态】前缀的批量填写行；只读输入框 / 禁用 fieldset / `aria-disabled` 判为不可操作；`pointer-events:none` 的原生复选框改点外层 label；同一行多个标签时只认文档顺序最近的；select 选项支持按 value 唯一匹配、选项文字重复判歧义；数字输入框按数值比较；控件收集异常不再丢报告；NLP 模式不带前缀的续行给出合并提示
- [x] 23. 后端：严格解析拒绝「取值里又出现动作」；宽松解析不再猜字段（输入 / 选择 / 单选缺等号、字段名里夹动作词 → 不规范化）、逗号只在后面紧跟另一个"字段=值"时才当分隔符；日志降为 debug
- [x] 24. 前端：`parseFormFill` 取值含动作返回 null（三端一致）
- [x] 25. 回归：引擎 `tsc` 通过、`form-fill.test.ts` 32 / 32（新增 8 例）、冒烟 S1–S4 在修复后的代码上复跑通过；后端全量 273 例 0 失败；前端全量 207 例通过
- [ ] 26. 执行引擎真实模型成功链路（E21）：引擎自身模型账号 403 额度用尽，属环境限制，未取得证据
