# Tasks: plugin-json-injection

## 1. 环境变量来源

- [x] 1. 新增迁移 `V20261208__environment_variable_sources.sql`（`environments.variable_sources`）
- [x] 2. red → green：`util/VariableSources`（解析、对齐、序列化）+ `VariableSourcesTest`
- [x] 3. red → green：`EnvironmentService` 创建 / 更新时对齐来源，`putVariable` 支持来源参数，`putPageData` 写入分组数据 + `EnvironmentVariableSourceTest`
- [x] 4. `EnvironmentController` 新增变量接口支持 `source`
- [x] 5. 前端 `EnvironmentEditor`：来源标签列、导入标记、随变量保存

## 2. 平台接收页面数据

- [x] 6. `CreateAndExecuteRequest.midsceneJson`、`CreateAndExecuteResponse.pageDataConflicts`
- [x] 7. `CreateAndExecuteService.importPageData`（必选执行环境、写入环境、返回冲突）+ `CreateAndExecutePageDataTest`
- [x] 8. red → green：标准化保留「批量填写：」行（`keepFormFillLines`）+ `NlpStandardizationFormFillTest`

## 3. 执行引擎

- [x] 9. red → green：`runFormFill` 视觉回退与页面桥（`visualFallbackPrompt`、`FormFillBridge`）+ `test/form-fill-fallback.test.ts`
- [x] 10. `yaml-runner` 把 Midscene agent 作为回退传入批量填写
- [x] 11. AI 优化提示词：自定义下拉框可以写进批量填写

## 4. 插件

- [x] 12. `auth.js` 增加获取执行环境列表
- [x] 13. 「填写本页数据」弹窗：读取当前页面表单、增删字段、改分组、JSON 预览与应用、保存为填写步骤
- [x] 14. 导出弹窗：执行环境下拉、页面数据清单（编辑 / 删除）、带页面数据时必选执行环境
- [x] 15. 导出请求带 `environmentId`、`midsceneJson`，提示冲突字段
- [x] 16. 重规划次数输入框显示默认值

## 5. 执行确认框

- [x] 17. 标题、分区间距、重规划次数默认值提示

## 6. 验证

- [x] 18. 后端全量单测、前端类型检查与单测、lint
- [x] 19. 接口实测（变量来源、页面数据写入、冲突、未选环境被拒）
- [x] 20. 插件端到端（`verification/e2e-plugin.cjs`）
- [x] 21. 平台前端端到端回归（`execution-entry-unify/verification/e2e-browser.cjs`，49/49）
