# 验收用例：项目执行方式优先于个人执行机地址

| 编号 | 场景 | 步骤 | 预期 |
|---|---|---|---|
| U1 | 项目 PLATFORM + 用户有个人地址 | 单测 `ExecutionDispatcherTest.projectPlatformOverridesPersonalUrl` | 返回 PLATFORM，不查询用户 |
| U2 | 项目 LOCAL + 用户无个人地址 | 单测 `projectLocalUsesLocal` | 返回 LOCAL |
| U3 | 项目 LOCAL + 用户有个人地址 | 单测 `projectLocalWithPersonalUrlUsesLocal` | 返回 LOCAL，地址解析仍走 `ExecuteServiceUrlResolver`（用户级优先） |
| U4 | 项目未设置 + 用户有个人地址 | 单测 `unsetProjectFallsBackToPersonalUrl` | 返回 LOCAL |
| U5 | 项目未设置 + 用户无个人地址 | 单测 `unsetProjectWithoutPersonalUrlUsesPlatform` | 返回 PLATFORM |
| U6 | 项目执行方式为 null | 单测 `nullProjectModeFallsBackToPersonalUrl` | 返回 LOCAL |
| U7 | 本地链路提交 | 单测 `localRouteSubmitsToEngine` | 项目 LOCAL 时正常调用本地执行机并写 RUNNING 账本 |
| U8 | 平台链路提交 | 单测 `platformRouteEnqueuesJob` / `platformRouteAppendsToBatchJob` / `platformRouteRequiresImageAndModel` | 入平台作业队列，不调用本地执行机 |
| A1 | API 实测 | 临时实例 18081，登录 sysadmin（`execute_service_url=http://localhost:3001`），对项目"测试项目1"（`execution_mode=PLATFORM`）的用例 `2090666783431925762` 调 `POST /api/platform/execute/cases/{id}` | 返回 32 位 executionId；`execution_record.status=PENDING`、`job_id` 非空、`execute_service_url=NULL`；`execution_jobs.status=QUEUED`、`engine_version=stp/execute:dev` |
| F1 | 前端诊断 | `ReadLints` 检查 `frontend/src/views/project-settings/index.vue` | 无诊断 |

单测代码位置：`backend/platform-service/src/test/java/com/smarttesting/platform/service/ExecutionDispatcherTest.java`
