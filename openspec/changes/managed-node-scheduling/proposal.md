# Proposal: 平台统一调度执行节点

## 背景 (Why)

执行引擎目前要求测试人员自行安装依赖、部署 `execute-service`，再按"用户级 > 项目级"配置一个固定的执行机地址。前序变更已备好三块积木：登录缓存可由平台携带（`login-cache-carry`）、模型配置可由平台下发（`execution-model-config`）、引擎可作为一次性容器运行（`engine-job-mode`）、节点可被平台联系（`node-agent`）。本变更把它们接成完整链路，让用户不部署任何东西就能执行用例。

## 变更内容 (What Changes)

- **执行方式并存**：项目新增"执行方式"（平台节点 / 本地执行机）。用户配置了个人执行机地址时仍走本地，否则按项目设置；已有执行机地址的项目迁移为"本地执行机"，其余默认"平台节点"。
- **统一派发入口**：所有执行入口（单用例、调试、创建并执行、批量、测试计划）收敛到一个派发服务，由它按执行方式走本地链路（现有代码不动）或平台节点链路。
- **平台节点链路**：平台预生成执行 ID，把一个执行单元（单用例一个作业；批量与测试计划各一个作业）排入平台侧队列，写好执行账本；节点长轮询时领取作业。
- **调度规则**：多节点对等，节点有空位且具备所需镜像版本时领取最早入队的作业；全忙时在平台侧排队。
- **平台节点为标准环境**：固定无头，忽略请求中的 `headless`；作业内串行（由引擎保证）；未单独配置执行模型时回退为生成模型。
- **平台接管状态**：状态查询接口对平台节点的执行改为读账本（含排队位置），不再代理到引擎；结果回调同时更新执行账本。
- **对账**：定时任务按节点心跳处理节点失联、作业丢失、派发后未启动三种情况；作业超过最大运行时长由 agent 停止容器。
- **批次收尾**：计划与非计划批量的"完成检测与合并"从 `@Async` 内存线程改为定时扫描数据库，两种执行方式共用；取消 30 分钟固定上限，改为按用例数计算最大运行时长。
- **镜像发布**：管理员在平台发布引擎镜像版本；心跳把目标版本下发节点，agent 自动拉取；作业只派给已具备该版本的节点。
- **取消**：一期只支持取消整个执行单元。
- **前端**：新增"执行节点"管理页（sysadmin：节点列表、创建节点、启用禁用、镜像发布）；项目设置页增加执行方式；排队与状态文案适配；轮询上限由 5 分钟放宽到 30 分钟。

不在范围：跨执行的登录方式互斥（已确认不做）；取消执行单元中的单条用例；纳管节点的有头模式；文件上传（二期）；节点标签调度（接口预留，默认不用）。

## Capabilities

### New Capabilities

- `execution-dispatch`：执行方式并存与统一派发入口，按用户与项目设置选择本地执行机或平台节点。
- `execution-job-queue`：平台侧作业队列与调度，节点按容量与镜像版本领取作业，可查询排队位置，可取消整个执行单元。
- `execution-state-ledger`：平台以执行账本为事实源对外提供状态，结果回调落账，并通过对账处理失联与丢失。
- `batch-finalization`：批次完成检测与报告合并由定时扫描驱动，两种执行方式共用。
- `engine-image-release`：管理员发布引擎镜像版本，节点自动拉取，作业按版本派发。

### Modified Capabilities

无（`openspec/specs/` 当前为空）。

## 依赖

必须在以下变更完成并验收后实施：`login-cache-carry`、`execution-model-config`、`engine-job-mode`、`node-agent`。

## 影响

- **后端**：`CaseExecutionService`、`CreateAndExecuteService`、`DebugExecutionService`、`BatchExecutionService`、`PlanExecutionService`、`ExecutionStatusSyncService`、`ExecutionCallbackController`、`ExecuteController`、`Project` 实体、`ExecutionRecord` 与 Mapper、`InternalNodeController`（长轮询接入派发）；新增派发、作业队列、对账、批次收尾、镜像发布相关的实体、Service 与 Controller。
- **前端**：新增 `views/nodes/index.vue`；`router/index.ts`、`components/layout/MainLayout.vue`、`views/project-settings/index.vue`、`stores/cases.ts`、`views/create/index.vue`、`components/BatchProgressDialog.vue`、`api/*`、`types/index.ts`。
- **接口**：状态查询、批量进度接口的响应字段保持兼容，新增排队相关字段；新增 sysadmin 管理端点。
- **数据**：`execution_jobs`、`execution_job_items`、`engine_image_versions` 三张新表，`projects.execution_mode` 与 `execution_record` 两个迁移。
- **行为变化**：平台节点上计划由"并行提交"变为串行（已确认）；批次收尾不再因平台重启而丢失（两种执行方式都受益）。
