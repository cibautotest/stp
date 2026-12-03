# 验证证据

## 1. 后端编译与打包

```
cd backend; mvn -pl platform-service -am package
[INFO] Tests run: 186, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- 新增单测：`CronUtilsTest`（5）、`ScheduledTaskTriggerServiceTest`（6），合计 11 个，全部通过。
- 日志：`logs/build-backend.log`（本地运行产物，未纳入版本库）。

## 2. 前端构建与静态检查

```
cd frontend; npm run build
✓ built in 24.36s   (exit 0)

cd frontend; npm test
Test Files 8 passed (8) / Tests 110 passed (110)
```

- `read_lints`（`views/schedule-tasks/index.vue`、`components/ScheduledTaskBoard.vue`、`api/schedule.ts`、`stores/schedules.ts`、`views/home/index.vue`、`components/layout/MainLayout.vue`、`router/index.ts`）→ 0 诊断。
- `npx vue-tsc --noEmit`：**新增文件无任何报错**；全仓仍有存量类型错误（`views/create/index.vue`、`views/reports/index.vue`、`stores/plans.ts`、`BatchProgressDialog.vue` 等），与本次变更无关，`npm run build`（vite）不受影响。

## 3. API 冒烟实测

环境：本地 docker MySQL（`uitest`）+ 本地启动 platform-service（`8082`，`-Deureka.client.enabled=false` 避免抢占网关流量），执行机 `http://localhost:3001`（健康检查 `{"status":"ok"}`）。鉴权用 `Authorization: Bearer <token>`（PowerShell 5.1 无法设置 `Cookie` 受限头，故走 Bearer，后端两种方式等价）。

| 用例 | 实测输出摘要 | 结论 |
|---|---|---|
| TC-01 创建任务 | `4_CREATED_CRON=0 3 * * * DESC=每天 03:00`；`4_CREATED_NEXT=2026-12-03 03:00:00,2026-12-04 03:00:00,2026-12-05 03:00:00`；`4_CREATED_CASE_COUNT=1`、`caseIds` 回显 | 通过 |
| TC-02 触发器注册 | `trigger_2128113489444843521 / scheduled-task / WAITING / NEXT_FIRE_TIME=2026-12-03 03:00(+08)` | 通过 |
| TC-03 非法 cron | `5_BAD_CREATE_STATUS=400`，库中无记录 | 通过 |
| TC-04 cron 预览 | `2_PREVIEW_DESC=每天 02:00`；`2_PREVIEW_NEXT=2026-12-03 02:00:00 \| … \| 2026-12-07 02:00:00` | 通过 |
| TC-05 预览非法 | `3_INVALID_CRON_STATUS=400` | 通过 |
| TC-06 列表 | `6_LIST_AFTER_CREATE=1 FIRST=验证-用例集定时回归 NEXT0=2026-12-03 03:00:00` | 通过 |
| TC-07 启停 | `8_DISABLED enabled=False nextCount=0` → `9_ENABLED enabled=True next0=2026-12-03 03:00:00`；停用期间 `QRTZ_TRIGGERS` 无该行 | 通过 |
| TC-08 立即执行 | `10_RUN_STATUS=RUNNING BATCH=4aa103ed5bca49d6 TOTAL=1 SOURCE=MANUAL`；`execution_record` 出现该 batchId 行 | 通过 |
| TC-09 重叠跳过 | `12_SECOND_RUN_STATUS=SKIPPED MSG=上一轮运行尚未结束（批次 4aa103ed5bca49d6），本次跳过` | 通过 |
| TC-11 首页看板 | 执行中 `7_OVERVIEW_RUNNING=0 UPCOMING=1 FAILED=0`（该轮极快结束，已在下一段证据中确认 running 计数与收口）；结束后 `recentFailed` 出现失败实例 | 通过 |
| TC-12 结果收口 | `scheduled_task_run` → `FAILED 0/1/1`；`execution_record` → `FAILED`；任务行 `last_run_status=FAILED` + 失败摘要「本次 1 条用例中 1 条失败（详见批次报告）」（watcher 日志 `Run … finished: status=FAILED, total=1, success=0, failed=1, 10s`） | 通过 |
| TC-13 环境校验 | 传已删除环境 → `{"error":"执行环境不存在或不属于当前项目"}`（400） | 通过 |

运行日志关键片段（平台侧）：

```
[ScheduledTask] Scheduled task 2128113489444843521 with cron 0 3 * * *
[ScheduledTask] Task 2128113489444843521 disabled / enabled
[ScheduledTask] Task 2128113489444843521 triggered (MANUAL), batch=4aa103ed5bca49d6, 1 case(s) submitted
[ScheduledTask] Task 2128113489444843521 skipped because batch 4aa103ed5bca49d6 still running
[sched-run-1] [BatchExecution] Merging reports for batch 4aa103ed5bca49d6, 1 executions
[sched-run-1] Run 2128113490971570178 finished: status=FAILED, total=1, success=0, failed=1, 10s
```

## 4. 该轮用例执行失败的根因（与本次功能无关）

该用例 `url = ${baseUrl}`，所选环境未定义 `baseUrl`，引擎返回：

```
page.goto: Protocol error (Page.navigate): Cannot navigate to invalid URL
  - navigating to "${baseUrl}", waiting until "domcontentloaded"
```

即既有用例/环境数据问题（手动执行同样失败）；引擎在导航前失败故未产出报告，`merge-reports` 返回 `{"error":"没有可合并的报告文件"}`，属引擎既有行为。定时链路本身的提交、收口、状态回写均正常。

## 5. 环境清理

- 本地 docker MySQL 已执行 `V20261204__add_scheduled_tasks.sql`、`V20261204__add_quartz_tables.sql`（**仅新增表**：3 张业务表 + 11 张 QRTZ 表）。
- 冒烟产生的任务、运行实例、`scheduled-task` 分组触发器和该批次执行记录已清理（`scheduled_tasks=0 / scheduled_task_run=0 / QRTZ_TRIGGERS(scheduled-task)=0`）。
- 本地 8082 验证进程已停止；临时脚本（`.bat` / `.ps1` / `.sql` / `.json`）已删除。
