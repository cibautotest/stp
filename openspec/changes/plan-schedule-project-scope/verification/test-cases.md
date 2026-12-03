# 验收用例：测试计划 / 定时任务页项目作用域

> 代码位置：`frontend/src/views/plans/index.vue`、`frontend/src/views/schedule-tasks/index.vue`

## 静态检查

| 编号 | 用例 | 步骤 | 预期结果 | 结果 |
|---|---|---|---|---|
| T1 | 测试计划页 lint | `read_lints` 检查 `views/plans/index.vue` | 0 error | 通过 |
| T2 | 定时任务页 lint | `read_lints` 检查 `views/schedule-tasks/index.vue` | 0 error | 通过 |
| T3 | 类型检查 | `cd frontend; npx vue-tsc --noEmit` 过滤这两个文件 | 无相关报错 | 通过 |

## 代码走查

| 编号 | 用例 | 检查点 | 预期结果 | 结果 |
|---|---|---|---|---|
| T4 | 计划页无项目下拉 | 模板 `toolbar-left` | 只有「当前项目：xxx」文本，无 `el-select` | 通过 |
| T5 | 计划页按项目请求 | `loadData` → `planStore.fetchPlans(projectId)` → `getPlans(projectId)` | 请求带 `projectId` 参数 | 通过 |
| T6 | 计划页兜底过滤 | `groupedPlans` | 只保留 `p.projectId === currentProjectId` | 通过 |
| T7 | 计划页新建归属 | `showCreateDialog` | `form.projectId = currentProjectId` | 通过 |
| T8 | 计划弹窗只读项目 | 弹窗「所属项目」 | 只读文本 `currentProjectName` | 通过 |
| T9 | 计划页切换刷新 | `watch(currentProjectId)` | 清空 `planCases`/`planCaseCounts`/`expandedPlans` 后 `loadData()` | 通过 |
| T10 | 定时任务页无项目下拉 | 模板 `toolbar-left` | 只有「当前项目：xxx」文本 | 通过 |
| T11 | 定时任务按项目请求 | `loadData` → `scheduleStore.fetchTasks(projectId)` → `getScheduledTasks(projectId)` | 请求带 `projectId`，计划/用例也只拉当前项目 | 通过 |
| T12 | 定时任务保存后刷新 | `confirmSave` / `handleToggle` / `handleRunNow` | 刷新统一使用 `currentProjectId` | 通过 |
| T13 | 定时任务新建归属 | `showCreateDialog` | `form.projectId = currentProjectId` | 通过 |
| T14 | 定时任务弹窗只读项目 | 弹窗「所属项目」 | 只读文本；已删除无入口的 `handleProjectChange` | 通过 |
| T15 | 定时任务切换刷新 | `watch(currentProjectId)` | 重新 `loadData()` | 通过 |

## 后端契约核对

| 编号 | 用例 | 检查点 | 预期结果 | 结果 |
|---|---|---|---|---|
| T16 | 计划列表过滤 | `TestPlanController#list` | `projectId` 非空走 `listByProject(projectId, userId, role)` | 通过 |
| T17 | 定时任务列表过滤 | `ScheduledTaskController#list` | `projectId` 非空走 `listByProject(projectId, userId, role)` | 通过 |

## 端到端（待部署后执行）

| 编号 | 用例 | 步骤 | 预期结果 |
|---|---|---|---|
| E1 | 计划页项目切换 | 顶部选 A → 打开测试计划页 → 顶部切到 B | 列表由 A 的计划整体替换为 B 的计划，无 A 的残留 |
| E2 | 定时任务页项目切换 | 顶部选 A → 打开定时任务页 → 切到 B | 列表随项目变化；A 的任务启用开关仍只操作 A 数据 |
| E3 | 新建归属校验 | 当前项目 A，新建定时任务（PLAN 类型） | 计划下拉只出现 A 的计划；保存后在 A 列表可见，切到 B 不可见 |
