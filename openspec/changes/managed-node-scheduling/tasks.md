# 任务清单：managed-node-scheduling

> 进度追踪唯一事实源：实施过程中实时勾选 [x]
> 前置：`login-cache-carry`、`execution-model-config`、`engine-job-mode`、`node-agent` 已完成并验收

## 1. 数据模型与派发内核

- [x] 1.1 新增迁移（实际版本号按仓库最大版本顺延）`V20261214.4__add_execution_jobs.sql`（`execution_jobs` 含 `missed_heartbeats`、`execution_job_items`、`engine_image_versions`）、`V20261214.5__add_reports_batch_unique.sql`；`projects.execution_mode` 与 `execution_record.job_id` / `node_id` 并入前者；追加 `V20261215__set_existing_projects_local.sql` 把存量项目统一设为本地执行机（用户确认），确认无 BOM 并在本地库执行成功
- [x] 1.2 新增 `ExecutionJob`、`ExecutionJobItem`、`EngineImageVersion` 实体与 Mapper，`Project`、`ExecutionRecord` 加字段；`cd backend; mvn -q -pl platform-service -am compile -DskipTests` 退出码 0
- [x] 1.3 新增 `ExecutionDispatcher`：执行方式判定（个人地址 → 项目 `LOCAL` → 平台）与两条链路；先写失败用例（判定矩阵三种情形）再实现
- [x] 1.4 平台节点链路提交：预生成 `executionId` 与 `jobId`、强制无头、执行模型回退、写 `PENDING` 账本、追加作业项、计算 `max_runtime_sec`；单测断言请求字段与落库内容
- [x] 1.5 批量封口 `seal(batchId)`；单测断言未封口的作业不会被领取
- [x] 1.6 `CaseExecutionService.execute`、`CreateAndExecuteService`、`DebugExecutionService`、`ExecutionService` 的"解析地址 → 调引擎 → 写账本"尾巴替换为 `dispatcher.dispatch(...)`；本地链路回归用例全部通过

## 2. 领取、状态与对账

- [x] 2.1 `InternalNodeController` 的长轮询接入派发：有空位 → 最早入队且镜像版本匹配的作业 → `DISPATCHED` → 返回载荷；无则挂起 25 秒后 204；单测覆盖"派发 / 版本不匹配 / 节点已禁用"
- [x] 2.2 作业事件处理：`STARTED` → `RUNNING`；`EXITED` / `START_FAILED` → 作业终态，未完成记录按 `cancelled` / `timedOut` / 其他 置为已取消或失败
- [x] 2.3 状态查询读账本：按 design D6 的映射构造响应并给出等待原因；单测覆盖四种展示状态与排队位次
- [x] 2.4 `ExecutionCallbackController` 回调落账（终态、幂等、两种执行方式）；单测覆盖"首次回调写入 / 重复回调不回退"
- [x] 2.5 对账定时任务：节点失联、作业丢失、派发未启动、取消下发；单测覆盖四种状态转换
- [x] 2.6 取消接口：排队中直接取消；已派发的置 `cancel_requested` 并经心跳下发；重复取消幂等
- [x] 2.7 排查并把所有按 `status = 'RUNNING'` 查询与统计的 SQL 改为把 `PENDING` 计入未完成（`countRunningByBatchId`、批量进度、首页统计）；单测覆盖

## 3. 批次收尾与镜像发布

- [x] 3.1 新增批次收尾定时扫描（5 秒，24 小时窗口，两种链路）；平台节点链路不请求节点，按 `batch-<batchId>` 关联合并报告；单测覆盖"可收尾 / 不可收尾 / 幂等"
- [x] 3.2 删除 `PlanExecutionService.waitForBatchCompletion` 与 `BatchExecutionService.monitorBatchCompletion`，`executePlanAsync` 改为"循环提交 + 封口"，计划结果更新迁入收尾；本地链路批量执行回归通过
- [x] 3.3 `reports` 加 `(batch_id, type)` 唯一索引（迁移先去重），保证只收尾一次
- [x] 3.4 镜像发布接口（sysadmin）：发布、版本历史；作业入队记录当时版本；心跳响应带 `desiredImage`；单测覆盖"发布新版本后已入队作业版本不变"

## 4. 前端

- [x] 4.1 新增 `views/nodes/index.vue` 与路由（`meta.role = 'sysadmin'`）、`MainLayout.vue` 菜单项、`api/nodes.ts`：节点列表、创建节点（凭证仅显示一次并给出接入命令）、启用禁用、镜像发布与历史
- [x] 4.2 `views/project-settings/index.vue` 增加执行方式单选，选平台节点时收起执行机地址并显示说明；`types/index.ts`、`api/project.ts` 同步
- [x] 4.3 `stores/cases.ts` 与 `views/create/index.vue` 的轮询上限由 100 次提高到 600 次，展示等待原因；`BatchProgressDialog.vue` 显示等待数
- [x] 4.4 状态文案映射抽为纯函数并写 Vitest；`npm run build` 通过，改动文件 `read_lints` 零错误

## 5. 验证与交付

- [x] 5.1 后端 `mvn compile`、引擎 `npx tsc`、前端 `npm run build` 退出码均为 0，记录到 `verification/evidence.md`
- [x] 5.2 端到端：发布镜像 → 创建节点并接入 → 在平台节点项目下执行单条用例 → 状态查询返回排队与位次 → 完成后报告可见；全程平台日志中没有任何请求发往节点
- [x] 5.3 端到端：执行一个 3 条用例的计划，确认同一容器内串行、合并报告生成、计划结果更新；执行期间重启平台，确认收尾仍然完成
- [x] 5.4 端到端：作业运行中停止 agent，60 秒后作业与用例变为失败（节点失联）；恢复 agent 后容器被清理
- [x] 5.5 回归：本地执行机项目（含配置了个人执行机地址的用户）的执行、批量、计划行为与变更前一致
- [x] 5.6 按 `verification/test-cases.md` 跑完全部验收用例，结论写入 `verification/report.md`
