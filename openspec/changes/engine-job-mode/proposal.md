# Proposal: 执行引擎作业模式与引擎镜像

## 背景 (Why)

平台纳管执行节点要求"一个执行单元一个全新容器，跑完即销毁"。现有执行引擎是一个常驻 HTTP 服务：收请求、进内存队列、由 Worker 池消费、状态存在内存 Map 里。这套形态无法直接装进一次性容器：

- 网关和平台需要能主动访问引擎查状态、取消，而纳管节点只允许节点主动连平台；
- 一次执行单元（单用例或一个测试计划）需要的"按顺序跑完再合并报告"没有入口，编排目前散落在平台的 `@Async` 线程里；
- 引擎没有 Dockerfile，`start` 脚本带 `chcp`，浏览器依赖系统 Chrome，都无法在 Linux 容器里运行。

因此给引擎增加第二种启动形态：**作业模式**。容器启动时读取一份作业文件，串行执行其中的用例，合并报告，然后退出。HTTP 模式原样保留，自建执行机不受影响。

## 变更内容 (What Changes)

- 新增作业入口 `job-main`：从作业目录读取 `job.json`，校验后逐条执行，可选合并报告，最后以退出码表示作业结果。
- 新增作业文件格式（`JobFile`）：`jobId` + `items[]`（与 `/execute/async` 请求体同构的 `TestCaseInput`，外加平台预生成的 `executionId`）+ `merge`（可选，`reportId`、`batchName`）。
- 作业内用例严格串行；每条用例开始前清空下载目录，避免前一条的下载文件干扰后一条的文件断言。
- 作业内每条用例沿用现有 Worker 逻辑：报告上传、缓存回传、录制脚本回传、结果回调平台全部复用，不新增回调类型。
- 退出码约定：`0` 全部用例到达终态（用例失败不算作业失败）；`2` 作业文件无效、合并失败或未捕获异常；`1` 进程异常退出。
- 新增 `CHROMIUM_SANDBOX` 配置（默认 `true`），三处浏览器启动传入 `chromiumSandbox`；容器内设为 `false`。
- `start` 脚本去掉 `chcp`，改为跨平台；Windows 控制台编码场景保留 `start:win`。
- 新增 `execute-service/Dockerfile` 与 `.dockerignore`：多阶段构建，含 Node 运行时、`dist` 产物、Google Chrome 稳定版、中文字体，以非 root 用户运行；**不包含 `.env`**。镜像 tag 与平台版本同号。

不在范围：节点 agent、平台侧调度与节点管理（见 `node-agent`、`managed-node-scheduling`）；SSE/WebSocket 进度推送在作业模式下的替代（前端只轮询状态，不消费步骤进度）；文件上传能力（二期）。

## Capabilities

### New Capabilities

- `engine-job-mode`：引擎可按作业文件串行执行多条用例并在结束后退出，退出码反映作业结果。
- `engine-image`：引擎可构建为可在 Linux 容器内运行的自包含镜像。

### Modified Capabilities

无（`openspec/specs/` 当前为空）。

## 影响

- **执行引擎**：新增 `src/job-main.ts`、`src/job/schema.ts`、`src/job/runner.ts`、`Dockerfile`、`.dockerignore`；`core/orchestrator.ts`（`createRecord`、`reportFileName` 抽为可复用函数）、`core/worker.ts`（作业内复用）、`core/yaml-runner.ts` 与 `core/code-runner.ts`（`chromiumSandbox`、下载目录清理）、`reports/merge.ts`（文件名映射）、`config.ts`、`package.json`。
- **平台**：本变更不新增平台接口，作业产物的平台侧处理在 `managed-node-scheduling` 中实现。
- **构建**：镜像构建需访问 npm 源与 Google 的 apt 源，内网需走镜像源（构建参数可配）。
- **兼容**：HTTP 模式为默认入口，自建执行机升级后行为不变。
