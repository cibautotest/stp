# 验收报告：定时任务执行 + 首页看板

## 结论

**代码完成，编译打包与单元测试通过；接口冒烟通过。端到端（真实 cron 触发、重启不丢）按用户要求交由用户自验。**

| 检查项 | 结果 |
|---|---|
| 后端 `mvn -pl platform-service -am package` | 通过（186 个单测，0 失败） |
| 新增单测（cron 工具 + 触发服务，11 个） | 通过 |
| 前端 `npm run build` | 通过（24.36s） |
| 前端 `npm test` | 通过（110 个用例） |
| 改动文件 `read_lints` | 0 诊断 |
| `vue-tsc --noEmit`（新增文件） | 无报错（全仓存量错误与本次无关） |
| API 冒烟（创建/列表/预览/启停/立即执行/重叠跳过/收口/overview/环境校验） | 通过 |
| 真实 cron 到点触发、服务重启对齐 | **未验（用户自验）** |
| 浏览器端页面交互（弹窗、cron 构建器、看板渲染） | **未验（用户自验）** |

## 交付物

**后端（platform-service）**

- 表结构：`sql/V20261204__add_scheduled_tasks.sql`（`scheduled_tasks` / `scheduled_task_cases` / `scheduled_task_run`）、`sql/V20261204__add_quartz_tables.sql`（11 张 QRTZ 表）
- 实体/Mapper：`ScheduledTask`、`ScheduledTaskCase`、`ScheduledTaskRun` + 3 个 Mapper（含自定义查询 XML）
- 调度：`config/SchedulingPoolConfig`、`config/SpringContextHolder`、`job/ScheduledTaskJob`、`service/ScheduledTaskQuartzSyncService`
- 业务：`service/ScheduledTaskService`、`ScheduledTaskTriggerService`、`ScheduledTaskRunWatcher`、`ScheduledTaskOverviewService`
- 接口：`controller/ScheduledTaskController`（`/api/platform/schedule-tasks/**`）、`util/CronUtils`、`model/*`
- 配置：`pom.xml` 增加 quartz 依赖；`application.yml` 增加 `spring.quartz`（JDBC store）与 `spring.task.scheduling.pool`
- 复用点：`PlanExecutionService.updatePlanExecutionResult(...)` 改为对外可调

**前端**

- `api/schedule.ts`、`stores/schedules.ts`
- `views/schedule-tasks/index.vue`（列表 + 新建编辑弹窗 + cron 构建器与预览 + 立即执行 + 执行历史抽屉）
- `components/ScheduledTaskBoard.vue`（首页看板）、`views/home/index.vue` 接入
- `router/index.ts`、`components/layout/MainLayout.vue` 新增「定时任务」菜单

## 已知限制 / 待用户确认

1. 定时任务**失败通知**未做（无通知基建），靠首页「最近失败」+ 任务列表徽标 + 报告中心暴露。
2. 报告中心/用例执行历史未打「定时来源」标签，需通过 `batchId` 回溯。
3. 调度为单实例 `isClustered=false`；多实例部署前需把该配置改为 `true`（QRTZ 表已就绪）。
4. 每套环境需手工执行两个 SQL（无 Flyway）。
5. 冒烟所选用例因 `url=${baseUrl}` 且环境无 `baseUrl` 而导航失败，属既有数据问题；请用一条可跑通的用例做端到端验证。

## 部署清单

- 服务器 MySQL：执行 `V20261204__add_scheduled_tasks.sql`、`V20261204__add_quartz_tables.sql`（先去 BOM）
- platform-service jar：`mvn -pl platform-service -am package -DskipTests` 后替换
- 前端 dist：`npm run build`
- execute-service：**无改动**
- Chrome 插件：**无改动**
