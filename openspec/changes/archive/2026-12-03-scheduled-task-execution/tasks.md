# 任务：测试用例 / 测试计划的定时任务执行

> 勾选状态为实施进度唯一事实源。

## 1. 数据层（M1）

- [x] 1.1 `sql/V20261204__add_scheduled_tasks.sql`：`scheduled_tasks` / `scheduled_task_cases` / `scheduled_task_run`（已去 BOM）
- [x] 1.2 `sql/V20261204__add_quartz_tables.sql`：Quartz 官方 MySQL InnoDB DDL（11 张 QRTZ_ 表，已去 BOM）
- [x] 1.3 `entity/ScheduledTask.java`、`entity/ScheduledTaskCase.java`、`entity/ScheduledTaskRun.java`
- [x] 1.4 `mapper/ScheduledTaskMapper.java`、`ScheduledTaskCaseMapper.java`、`ScheduledTaskRunMapper.java`（含按 task 查 caseId、按 status 查运行实例、24h 失败查询）

## 2. 调度基建（M1）

- [x] 2.1 `pom.xml` 引入 `spring-boot-starter-quartz`
- [x] 2.2 `application.yml` 增加 `spring.quartz`（JDBC store / 线程池 / StdJDBCDelegate / tablePrefix / misfireThreshold）与 `spring.task.scheduling.pool`
- [x] 2.3 `config/SchedulingPoolConfig.java`：`scheduledTaskExecutor` 专用线程池
- [x] 2.4 `service/ScheduledTaskQuartzSyncService.java`：注册 / reschedule / remove、`nextFireTime` 查询、启动对齐器（`ApplicationReadyEvent`）
- [x] 2.5 `job/ScheduledTaskJob.java` + `config/SpringContextHolder.java`：Quartz Job 经静态上下文取业务 Bean
- [x] 2.6 修正 Quartz 配置：不显式指定 `org.quartz.jobStore.class`（否则 Boot 不注入数据源，启动报 `DataSource name not set`）

## 3. 业务服务与接口（M2）

- [x] 3.1 `service/ScheduledTaskService.java`：CRUD（含用例快照事务写）、cron 校验、权限过滤、启用切换、视图组装（目标名/用例数/下次执行时间/用例快照 caseIds）
- [x] 3.2 `service/ScheduledTaskTriggerService.java`：单次触发的提交逻辑（重叠跳过、目标解析与剔除、批次提交、失败落库、创建者→项目级执行机回退）
- [x] 3.3 `service/ScheduledTaskRunWatcher.java`：`@Async("scheduledTaskExecutor")` 批次收口 + 合并报告 + 回写任务/计划结果
- [x] 3.4 `service/ScheduledTaskOverviewService.java`：首页 overview 三段聚合
- [x] 3.5 `model/`：`ScheduledTaskRequest`、`ScheduledTaskView`、`ScheduledTaskRunView`、`ScheduledTaskOverview`、`CronPreviewResponse`（cron 预览用查询参数，未单独建请求体）
- [x] 3.6 `controller/ScheduledTaskController.java`：`/api/platform/schedule-tasks`（list/create/get/update/delete/toggle/run/runs/overview/cron-preview）
- [x] 3.7 `PlanExecutionService.updatePlanExecutionResult(...)`：public 包装供定时计划执行复用

## 4. 前端定时任务页（M3）

- [x] 4.1 `api/schedule.ts` + `stores/schedules.ts`（统一解包 AxiosResponse 类型）
- [x] 4.2 `views/schedule-tasks/index.vue`：列表（周期/环境/启用开关/上次执行/下次执行/操作）
- [x] 4.3 新建·编辑弹窗：计划下拉 / 用例多选（同项目、可上移下移排序）、cron 快捷模式 + 原文 + 未来 5 次预览、环境可空、启用开关
- [x] 4.4 执行历史抽屉（运行实例 + 批次进度弹窗 + 合并报告链接）
- [x] 4.5 `router/index.ts` + `components/layout/MainLayout.vue` 菜单项（`/schedule-tasks`，位于「测试计划」之后）

## 5. 首页窗口（M3）

- [x] 5.1 `components/ScheduledTaskBoard.vue`：执行中 / 最近 24h 失败与跳过 / 待执行下一次，10s 轮询，空态常驻
- [x] 5.2 `views/home/index.vue` 接入（统计卡下方、图表上方）
- [x] 5.3 `stores/schedules.ts` 汇总接口封装与静默失败处理

## 6. 测试与验收（M4）

- [x] 6.1 JUnit：`CronUtilsTest`（5 段→Quartz 转换、非法表达式、未来触发时间、可读描述）+ `ScheduledTaskTriggerServiceTest`（禁用不触发、重叠跳过、全部用例删除 NO_CASES、正常批次提交、执行机回退、项目删除自禁用）
- [x] 6.2 `mvn -pl platform-service -am package` 通过（含全部 186 个单测，0 失败）
- [x] 6.3 API 冒烟：创建 / 列表 / cron-preview / 非法 cron 400 / 启停 / 立即执行 / 重叠跳过 / runs / overview（PowerShell 实测，证据见 `verification/evidence.md`）
- [x] 6.4 前端 `npm run build` 通过、`read_lints` 零错误（`vue-tsc` 全仓存量类型错误与本变更无关，新增文件无报错）
- [x] 6.5 `verification/`：test-cases.md、evidence.md、report.md

## 7. 交给用户执行的验收项

- [ ] 7.1 服务器 MySQL 执行两个 SQL（先去 BOM）
- [ ] 7.2 重新打包 platform-service jar 与前端 dist 并部署
- [ ] 7.3 端到端：建任务 → 立即执行 → 首页窗口看到执行中 → 批次完成后看合并报告；等待一次真实 cron 触发
