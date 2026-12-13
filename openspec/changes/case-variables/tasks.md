# Tasks: case-variables

## 后端

- [x] 1. Flyway 脚本 `V20261213__add_case_variables.sql`；`TestCase` 增加 `caseVariables` / `caseVariableSources`
- [x] 2. 新增 `util/CaseVariables`（规范化、保留名校验、扁平化）+ 单测
- [x] 3. `EnvironmentService`：顶层保留名 `case` / `env` 拒绝保存 + 单测
- [x] 4. `ParameterService.resolve` 支持前缀解析（红 → 绿）+ 单测
- [x] 5. `CaseExecutionService`：接入用例变量；登录方式里的 `${case.` 转义 + 单测
- [x] 6. `DebugExecutionService`、`CreateAndExecuteService`、`TestCaseController` 保存与透传 `caseVariables`
- [x] 7. `ParameterController`、`ParameterizationController`、`NlpOptimizeController` 请求增加 `caseVariables`
- [x] 8. `NlpParameterizationService`：带前缀变量表、跨来源同路径 `requireChoice`、新变量重名检查 + 单测
- [x] 9. `NlpOptimizeService`：变量表带前缀，`requireChoice` 条目不自动替换
- [x] 10. `TestCaseService`：环境变量引用统计排除 `case.` 前缀引用

## 前端

- [x] 11. `types`、`api`、`stores/cases`：`PlaceholderSource` 增加 `case`，用例与请求类型增加 `caseVariables`
- [x] 12. `utils/placeholder.ts`：虚拟变量树、顶层合并联想、来源标注、本地状态判定、前缀拆分 + 单测
- [x] 13. 联想展示：`placeholder-extension.ts`、`PlaceholderInput.vue`、`VariablePickerDialog.vue` 标注来源
- [x] 14. `PlaceholderPopover.vue` 及宿主（`PlaceholderInput` / `PlaceholderEditor` / `CodeViewer`）：来源卡片区分三级、无前缀引用的改写
- [x] 15. `usePlaceholderSuggestions`、`usePlaceholderResolution` 接入用例变量
- [x] 16. 新增 `CaseVariablesEditor.vue`（列表 / JSON / 导入 / 导出 / 引用数）
- [x] 17. 创建页（折叠区）、详情页（页签）：用例变量随用例保存；执行确认框分组；替换预览来源标签
- [x] 18. 参数化工作台（两个）与 `OptimizeNotes`：候选来源标注、两边都有时必须选择、新变量去向切换；登录方式字段只列环境变量并给出提示

## 验证

- [x] 19. 后端编译 + 单测通过（347 个用例）
- [x] 20. 前端类型检查、`read_lints` 零错误、单测通过（279 个用例）
- [x] 21. API 实测：保存用例变量、解析接口、参数化接口、执行下发
- [x] 22. 端到端：详情页定义用例变量 → `${` 联想 → 替换预览 → 执行，证据写入 `verification/`
