# 验收用例清单：定时任务执行 + 首页看板

> 单测代码位置：`backend/platform-service/src/test/java/com/smarttesting/platform/{util/CronUtilsTest,service/ScheduledTaskTriggerServiceTest}.java`
> API 用例的命令与实测结果见 `evidence.md`。

## 一、单元测试覆盖（已自动化，red→green）

| 编号 | 覆盖点 | 断言 | 代码位置 |
|---|---|---|---|
| UT-01 | 5 段 cron 转 Quartz 表达式 | `0 2 * * *` → `0 0 2 * * ?`；`30 9 * * 2` → `0 30 9 ? * 2`；`0 8 1 * *` → `0 0 8 1 * ?` | `CronUtilsTest#toQuartzExpression` |
| UT-02 | 非法 cron 识别 | 小时越界 `0 25 * * *`、乱码、空/null 均返回 false | `CronUtilsTest#invalidExpressions` |
| UT-03 | 未来触发时间 | `0 2 * * *` 取 5 次：均为 02:00、逐日递增、严格有序 | `CronUtilsTest#nextTimesOfDailyCron` |
| UT-04 | 非法表达式不抛异常 | 返回空列表 | `CronUtilsTest#nextTimesOfInvalidCron` |
| UT-05 | 可读描述 | 每天/每周/每月三种形态；非法表达式返回「无效表达式」 | `CronUtilsTest#describe` |
| UT-06 | 禁用任务不触发 | 返回 null，不写运行实例、不提交用例 | `ScheduledTaskTriggerServiceTest#disabledTaskIsNotTriggered` |
| UT-07 | 上一轮未结束则跳过 | 写 `status=SKIPPED` 运行实例，message 含运行中批次号，不提交执行 | `#skipWhenPreviousRunStillRunning` |
| UT-08 | 用例全被删除 | `status=NO_CASES`，message 含「已剔除 2 条已删除用例」 | `#noCasesWhenAllDeleted` |
| UT-09 | 正常批次提交 | 剔除 1 条已删用例后提交 2 条、`total_cases=2`、有 batchId、交给 watcher 收口 | `#submitRemainingCasesAsBatch` |
| UT-10 | 执行机回退 | 创建者解析失败 → 回退项目级并继续执行 | `#fallbackToProjectLevelExecuteService` |
| UT-11 | 项目已删除 | `status=FAILED`「项目已删除」+ 自动移除触发器 | `#failAndDisableWhenProjectDeleted` |

## 二、API 验收用例（冒烟已跑，端到端由用户复跑）

| 编号 | 用例 | 步骤 | 预期 |
|---|---|---|---|
| TC-01 | 创建用例集任务 | `POST /api/platform/schedule-tasks`，`targetType=CASE`、1 条用例、`cronExpression=0 3 * * *` | 201；`cronDescription=每天 03:00`；`nextFireTimes` 3 条且首条为次日 03:00；`caseCount=1`；`caseIds` 回显 |
| TC-02 | 触发器注册 | 建任务后查 `QRTZ_TRIGGERS` | 出现 `trigger_{taskId}` / 分组 `scheduled-task` / 状态 `WAITING` |
| TC-03 | 非法 cron 拒绝 | `POST` 同样体但 `cronExpression=0 25 * * *` | 400，不写库、不注册触发器 |
| TC-04 | cron 预览 | `GET /schedule-tasks/cron-preview?cronExpression=0 2 * * *&count=5` | 描述「每天 02:00」，5 个 02:00 时间点 |
| TC-05 | cron 预览非法 | 同上传 `0 25 * * *` | 400 + `error` 文案 |
| TC-06 | 列表与过滤 | `GET /schedule-tasks?projectId={p}` | 仅该项目任务，含 `projectName/environmentName/nextFireTimes` |
| TC-07 | 启用/停用 | `POST /{id}/toggle?enabled=false` 再 `true` | 停用后 `nextFireTimes=[]` 且 `QRTZ_TRIGGERS` 无该行；启用后恢复 |
| TC-08 | 立即执行 | `POST /{id}/run` | 202；`status=RUNNING`、`triggerSource=MANUAL`、有 batchId；`execution_record` 出现该 batchId 记录 |
| TC-09 | 重叠跳过 | 上一轮仍 RUNNING 时再次 `POST /{id}/run` | 返回 `status=SKIPPED`，message「上一轮运行尚未结束（批次 x），本次跳过」 |
| TC-10 | 运行历史 | `GET /{id}/runs` | 返回按时间倒序的运行实例，含成功/失败数、耗时、合并报告 URL（有则填） |
| TC-11 | 首页看板 | 执行中调 `GET /schedule-tasks/overview` | `running[]` 含该任务且进度数字实时；`upcoming[]` 含下次执行；结束后 `recentFailed[]` 出现失败实例 |
| TC-12 | 结果收口 | 批次完成后查 `scheduled_task_run`、`scheduled_tasks` | run 状态非 RUNNING，`success+failed=total`；任务 `last_run_status/last_batch_id/last_error` 已回写 |
| TC-13 | 环境校验 | 更新任务传已删除的 `environmentId` | 400「执行环境不存在或不属于当前项目」 |
| TC-14 | 删除任务 | `DELETE /{id}` | 204；逻辑删除；`QRTZ_TRIGGERS` 该行移除 |
| TC-15 | 首页空态 | 无任何任务时打开首页 | 卡片常驻，显示「当前没有执行中的定时任务」 |

## 三、端到端（交由用户在其环境执行）

| 编号 | 用例 | 步骤 | 预期 |
|---|---|---|---|
| E2E-01 | 计划类任务真实触发 | 建 `targetType=PLAN` 任务，cron 设为 2 分钟后 → 等待触发 | 首页窗口出现执行中；批次完成后计划 `last_execution_result` 更新、生成批次合并报告 |
| E2E-02 | 重启不丢 | 任务存在时重启 platform-service，等触发时间 | 无需手工重建即触发（启动对齐器重建触发器） |
| E2E-03 | 前端管理闭环 | 页面新建 → 编辑 cron → 停用 → 启用 → 立即执行 → 历史抽屉看报告 | 各步与接口行为一致，无前端报错 |
