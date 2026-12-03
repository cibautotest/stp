# 任务：测试计划 / 定时任务页去掉页面级项目选择框

> 勾选状态为实施进度唯一事实源。

## 1. 测试计划页

- [x] 1.1 顶部「全部项目」下拉替换为只读「当前项目：xxx」（`views/plans/index.vue`）
- [x] 1.2 `filterProjectId` 移除，改为 `currentProjectId` / `currentProjectName` 计算属性
- [x] 1.3 `loadData` 先取项目再带 `projectId` 拉计划；`groupedPlans` 按当前项目兜底过滤
- [x] 1.4 监听当前项目变化，清理计划用例缓存后重新加载
- [x] 1.5 新建/编辑弹窗「所属项目」改为只读文本，新建计划归属当前项目

## 2. 定时任务页

- [x] 2.1 顶部「全部项目」下拉替换为只读「当前项目：xxx」（`views/schedule-tasks/index.vue`）
- [x] 2.2 `filterProjectId` 移除，改为 `currentProjectId` / `currentProjectName`
- [x] 2.3 `loadData` 带 `projectId` 拉计划/用例/定时任务；保存、启停、立即执行后的刷新统一用当前项目
- [x] 2.4 监听当前项目变化并重新加载
- [x] 2.5 新建/编辑弹窗「所属项目」改为只读文本，新建任务归属当前项目；删除失效的 `handleProjectChange`

## 3. 验证与纳管

- [x] 3.1 `read_lints` 两个改动文件零错误
- [x] 3.2 `vue-tsc --noEmit` 对两文件无新增类型错误
- [x] 3.3 核对后端列表接口 `projectId` 过滤契约（`TestPlanController`、`ScheduledTaskController`）
- [x] 3.4 填写 `verification/`（用例清单 + 证据 + 结论）
- [ ] 3.5 部署前端 dist 后做一次浏览器点检（切换顶部项目，两页列表随之变化）
