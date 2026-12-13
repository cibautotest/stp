# Tasks: nlp-parameterize-workbench

## 纯逻辑

- [x] 1.1 `utils/parameterizeCards.ts`：`toParamCards` / `exactSelections` / `mergeSelections` / `selectedHitCount`
- [x] 1.2 Vitest：卡片归一化、默认勾选只含精确匹配、合并时保留已勾选且不自动勾选新项（9 条）

## 组件

- [x] 2.1 `components/common/NlpParameterizeWorkbench.vue`：三栏骨架 + 打开即拉精确匹配（不调模型）
- [x] 2.2 左栏：阶段行（本地精确匹配 / AI 解析）+「AI 解析参数化」按钮 + reasoning 流式（自动贴底、上翻暂停）+ 失败重试
- [x] 2.3 中栏：候选卡（精确/AI 标记、换绑、影响行预览、全部生效/全部撤销、空态内联环境选择）
- [x] 2.4 右栏：只读 `${}` 高亮预览 + 已替换处数统计
- [x] 2.5 采纳/取消：未采纳关闭二次确认；采纳只写回草稿
- [x] 2.6 `components/common/index.ts` 导出

## 接线

- [x] 3.1 创建页描述下方加「智能参数化」按钮（AI 优化左侧），采纳后写 `nlpInstruction` 并重建气泡
- [x] 3.2 详情页描述下方加「智能参数化」按钮，采纳后写 `nlpText`（既有 watcher 重建气泡 + `saveCaseSteps`）

## 追加（采纳后不标红）

- [x] 5.1 `stepBubbles.confirmSteps`：状态归为 optimized、清空 issues（空指令行仍留待人工处理）
- [x] 5.2 创建页 / 详情页的「应用」「采纳」写回点统一调用，工作台内部仍保留原始警告
- [x] 5.3 单测 3 条（清状态、不改原数组、空指令保留）

## 验证

- [x] 4.1 `npm run type-check` 零错误、改动文件 `read_lints` 零诊断
- [x] 4.2 `npx vitest run` 全绿（24 文件 / 261 条）
- [x] 4.3 `npm run build` 通过（31.00s）
- [x] 4.4 API 实测 `/parameterize/propose/local`（2 条精确匹配、无模型）与 `/parameterize/stream`（started→exact→variables→reasoning→ai→complete）
- [ ] 4.5 浏览器端三栏交互人工点验（Docker 环境，需重建镜像后走一遍）
- [x] 4.6 `verification/`（test-cases / evidence / report）齐全
