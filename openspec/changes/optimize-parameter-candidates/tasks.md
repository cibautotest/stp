# Tasks: optimize-parameter-candidates

## 后端

- [x] 1. `NlpParameterizationService`：`Item` 新增 `alternatives` / `aiDecided`；新增 `RankedOption` 与 `rankOptions`；提示词增加 `also`；`applyAi` 解析并校验 `also`
- [x] 2. `NlpOptimizeResult`：新增 `guessedParameters`、`candidates`（`Candidate` / `Option`）
- [x] 3. `NlpOptimizeService`：`applyParameterization` 直接应用推测项、按变量合并候选、步骤标待确认并加 issue；摘要与日志补充
- [x] 4. 单测：`NlpParameterizationServiceTest` +3（`semanticAlternatives`、`rankOptionsAmbiguous`、`rankOptionsSemantic`），`NlpOptimizeServiceTest` +3（推测项被应用为猜测、语义项被应用、无出现位置的保持为建议）

## 前端

- [x] 5. `api/nlp.ts`：`NlpOptimizeOption`、`NlpOptimizeCandidate`，结果增加 `guessedParameters` / `candidates`
- [x] 6. `utils/parameterCandidates.ts`（`rebindParameter` / `rebindCandidate` / `optionsFor` / `unconfirmedNames` / `isValidVariablePath`）+ 单测 14 例（红 → 绿）
- [x] 7. `composables/useParameterCandidates.ts`
- [x] 8. `StepBubbles.vue`：参数 token 有候选时渲染 `el-popover`（候选按钮 + 自定义输入 + 错误提示、来源标签）；`OptimizeNotes.vue` 增加"待确认参数"
- [x] 9. `NlpOptimizeDialog.vue`、`views/create/index.vue` 接入

## 验证

- [x] 10. 后端编译通过；相关单测 52 例通过（`NlpParameterizationServiceTest` 31、`NlpOptimizeServiceTest` 21）；后端全量 238 例 0 失败
- [x] 11. 前端 `vue-tsc --noEmit` 通过；改动文件 `read_lints` 零错误；前端全量单测 13 文件 184 例通过
- [x] 12. 浏览器实测（真实 Chrome，优化接口用模拟响应）：默认替换 + 待确认标记 + 下拉排序 + 换候选 + 非法自定义 + 合法自定义 + 应用写回，8 项断言通过
- [ ] 13. 真实模型成功路径：待模型额度恢复后跑一次（本次模型 `403 Free quota exhausted`，见 `verification/report.md`）
