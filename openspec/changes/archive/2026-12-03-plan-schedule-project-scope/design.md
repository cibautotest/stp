# 设计：测试计划 / 定时任务页项目作用域收敛

## 背景

- 全局当前项目：`stores/project.ts` 的 `currentProject`，由 `MainLayout.vue` 顶部下拉调用 `selectProject` 维护，并持久化到 `localStorage.currentProjectId`。
- 后端列表接口已支持按项目过滤：
  - `TestPlanController#list` → `projectId` 非空走 `testPlanService.listByProject(projectId, userId, role)`；
  - `ScheduledTaskController#list` → `projectId` 非空走 `scheduledTaskService.listByProject(projectId, userId, role)`。

## 关键决策

### 1. 复用全局当前项目，不引入页面级项目状态

删除两页的 `filterProjectId`，改用 `currentProjectId = currentProject?.id`、`currentProjectName = currentProject?.name`。页面不再有能力跨项目查看。

### 2. 列表请求带 projectId + 前端兜底过滤

- 拉取顺序：先 `projectStore.fetchProjects()` 确保 `currentProject` 就绪，再带 `projectId` 拉计划/定时任务；
- 前端仍按 `projectId` 对 store 数据做一次过滤（`groupedPlans` 中），避免项目切换瞬间 store 残留上个项目的数据被渲染。

### 3. 项目切换用 watch 驱动刷新

`watch(() => currentProjectId, ...)` 在 id 变化时重新 `loadData()`；计划页同时清理 `planCases` / `planCaseCounts` / `expandedPlans`，防止新项目下用旧项目缓存的用例列表渲染。忽略 `prev === id` 与空 id，避免首次 `fetchProjects` 赋值时的无效重复加载。

### 4. 弹窗项目字段改为只读展示

- 表单仍保留 `projectId` 字段（提交接口必填），创建时取 `currentProjectId`；
- UI 用文本展示当前项目名，不再给选择能力，避免"在 A 项目上下文创建 B 项目任务"；
- 未选项目时 `confirmSave` 拦截并提示「请先在顶部导航栏选择当前项目」。

### 5. 无后端改动

后端保留 `projectId` 可选（首页看板、管理端聚合仍需全量），本次只收敛这两个页面的入口。

## 风险与取舍

| 风险 | 处理 |
|---|---|
| 首屏可能触发两次 `loadData`（`fetchProjects` 赋值 currentProject 触发 watch） | 可接受；第二次因 id 已相同不会继续循环 |
| 无任何项目的用户 | 列表为空，创建时提示先在顶部选择项目 |
| 定时任务历史抽屉 | 只按 taskId 查询，不受项目范围影响 |
