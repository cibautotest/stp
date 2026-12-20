# 验证用例清单

## 后端

| 编号 | 用例 | 步骤/输入 | 预期 | 对应测试/位置 |
|---|---|---|---|---|
| B1 | 目录子孙解析 | 构造 root → child → grandchild / other 目录，调用 `CaseDirectoryService.collectDescendantIds` | 返回包含 root/child/grandchild，不含 other；root 为空返回空集 | `CaseDirectoryServiceTest`（新增） |
| B2 | 计划信息部分更新 | `PATCH /api/platform/plans/{id}` body `{name}` 或 `{description}` | 仅更新提供的字段；空名称返回 400 | 编译 + 代码走查（环境可用时 API 实测） |
| B3 | 计划概览 | `GET /api/platform/plans/{id}/overview` | 返回 plan、createdByName、caseCount、lastReport（经 last_report_id，无则 null） | 编译 + 代码走查（环境可用时 API 实测） |
| B4 | 关联/未关联分页 | `GET /plans/{id}/cases/paged`、`GET /plans/{id}/cases/unassociated` 带 page/size/directoryId/keyword | 已关联按 sort_order 排序且目录含子目录；未关联排除已关联用例 | 编译 + 代码走查（环境可用时 API 实测） |
| B5 | Flyway 迁移 | 启动 platform-service | 自动执行 `V20261219.1`，test_plans 增加 last_report_id 并回填 | 编译 + 迁移脚本检查（环境可用时启动验证） |

## 前端

| 编号 | 用例 | 步骤 | 预期 | 对应测试/位置 |
|---|---|---|---|---|
| F1 | 路由与详情页结构 | 访问 `/plans/:id` | 显示「测试计划概览」「关联测试用例」两页签 | `views/plans/detail.vue` + `router/index.ts` |
| F2 | 概览内联改名/描述编辑 | 修改名称/描述保存、空名称校验 | 调用 `updatePlanInfo`，成功后刷新并提示 | `views/plans/detail.vue` |
| F3 | 概览执行配置 | 打开执行配置弹窗保存、清除配置 | 调用现有 `updatePlanExecutionConfig` 并刷新摘要 | `views/plans/detail.vue` |
| F4 | 关联用例页签 | 目录树（含子目录）+ 关键词 + 分页 + 移除 + 关联用例弹窗多选 | 调用分页/未关联分页/添加/移除接口并刷新计数 | `views/plans/detail.vue` |
| F5 | 计划列表精简 | 列表页查看与操作 | 仅有名称内联改名、保留标签、执行/编辑/删除；无展开、无结果标签/时间、无执行配置弹窗 | `views/plans/index.vue` |
| F6 | 执行跳转 | 点击执行 | 跳转 `/reports/plans?planReportId=<id>` 并自动打开抽屉；running 时轮询刷新 | `views/plans/index.vue`、`views/reports/plans.vue` |
| F7 | 共享报告抽屉 | 用例报告列表与计划报告用例列表点击「查看报告」 | 两处均原位打开同一抽屉（四页签功能一致），计划报告用例列表无「查看记录」按钮 | `components/reports/ReportDetailDrawer.vue`、`views/reports/index.vue`、`views/reports/plans.vue` |
| F8 | 前端类型与单测 | `npm run type-check`、`npm test`、`npm run build` | 全部通过 | 命令输出记录于 evidence.md |
