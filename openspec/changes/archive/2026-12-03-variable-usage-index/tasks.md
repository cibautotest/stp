# 任务：变量引用索引

## 1. 后端

- [x] 1.1 SQL 迁移 `V20261203__add_case_variable_refs.sql`：`test_cases.variable_refs TEXT`
- [x] 1.2 `TestCase` 实体新增 `variableRefs`（`@Size(max=20000)`）
- [x] 1.3 `TestCaseService`：`computeVariableRefs`（nlp/yamlFlow/script/url 合并去重保序、跳过 `$${}`）、`refreshVariableRefs`、`variableUsage(projectId)`、`rebuildVariableRefs(projectId)`（幂等）
- [x] 1.4 4 个写入点挂 `refreshVariableRefs`：create / update / CreateAndExecuteService / standardizeBatch / InternalScriptController
- [x] 1.5 `TestCaseController`：`GET /cases/variable-usage`、`POST /cases/rebuild-variable-refs`
- [x] 1.6 `TestCaseVariableRefsTest`（5 条：四字段合并保序、转义跳过、无占位符、数组下标路径、写回字段）

## 2. 前端

- [x] 2.1 `api/cases.ts`：`getVariableUsage` / `rebuildVariableRefs` + 类型
- [x] 2.2 `components/env/VariableUsageDialog.vue`：引用明细（用例名 + 执行模式，点击新标签打开详情）
- [x] 2.3 `EnvironmentEditor` 列表视图新增「引用」列（`N 处` / `无引用`，可点）
- [x] 2.4 `EnvironmentEditor` JSON 视图右侧「变量引用」面板（叶子 + 引用数，可点、可刷新；映射为空时自动重建一次）
- [x] 2.5 进入环境编辑器时拉一次整份项目级映射

## 3. 验证

- [x] 3.1 后端 `mvn -pl platform-service -am test`（175 tests 全绿）
- [x] 3.2 前端 `vitest run`（110 tests）+ `npm run build`
- [x] 3.3 API 实测：建用例→`variableRefs` 写入；`variable-usage` 返回三条路径映射；更新 NLP 后引用重算且 `$${}` 被跳过；重建接口幂等
- [x] 3.4 写入 `verification/`（test-cases.md / evidence.md / report.md）
- [ ] 3.5 部署后人工回归：列表视图点「N 处」看明细、JSON 视图侧栏点击、跳转用例详情
