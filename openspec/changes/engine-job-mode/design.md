# Design: 执行引擎作业模式与引擎镜像

## Context

动机见 `proposal.md`。与设计相关的现状：

- `src/index.ts` 装配顺序：`getConfig()` → `getQueue()` → `CancelManager` → `ExecutionStore`（内存 Map）→ `ReportManager` → `Orchestrator`（构造时即 `new WorkerPool(...)` 并 `start()`）→ 报告清理 cron → Fastify 监听。无依赖注入容器，全部构造函数注入。
- `Worker.execute(task: QueueTask)` 是单条用例的完整闭环（执行 → 上传报告 → 回传缓存 → 回传录制脚本 → 回调平台 → 更新 store → 发进度事件），但它读取 store 记录并在收尾时 `this.store.get(executionId)!`，记录必须事先存在。记录由 `Orchestrator.createRecord` 创建。
- 报告写盘文件名是 `reportFileName`（`Orchestrator.reportFileName(name)` = `<用例名>-<yyyyMMddHHmmss>`），上传时的报告 ID 是 `executionId`。`BatchReportMerger.mergeReports` 按 `${REPORT_DIR}/${executionId}.html` 查找文件。
- 三处浏览器启动都是 `chromium.launch({ headless, channel: 'chrome', args: [...] })`。
- `package.json` 的 `start` 为 `chcp 65001 && node dist/index.js`；没有 `Dockerfile`。

## Goals / Non-Goals

**Goals:**

- HTTP 模式与作业模式共用同一份 `Worker`、runner、上传与回调代码，不出现第二套执行逻辑。
- 作业模式的接口面只有一个：作业文件。

**Non-Goals:**

- 作业内的进度文件或取消信号文件（取消由节点 agent 停容器实现）。
- 作业模式下的 SSE / WebSocket。

## Decisions

### D1 作业入口是独立文件，不复用 `index.ts` 的装配

新增 `src/job-main.ts`，与 `src/index.ts` 并列，由 `npm run job` 启动。它不创建队列、Worker 池、HTTP 服务和清理 cron，只构造 `ExecutionStore`、`ReportManager`、`CancelManager`、`ProgressBus`（Worker 构造函数需要）和一个 `Worker`。
备选：给 `index.ts` 加启动参数分支 —— 会让常驻服务的入口背上一次性作业的分支，且难以保证"不监听端口"。

### D2 作业文件格式

```jsonc
// ${STP_JOB_DIR}/job.json
{
  "jobId": "3f2a…",                       // [A-Za-z0-9_-]{1,128}
  "items": [                               // 至少 1 条，按顺序执行
    { "executionId": "…", "id": "<caseId>", "name": "…", "nlp": "…", "…": "与 /execute/async 请求体同构" }
  ],
  "merge": { "reportId": "batch-<batchId>", "batchName": "…" }   // 可选
}
```

`items[]` 的校验复用 `api/schemas.ts` 的 `executeAsyncSchema`，再叠加 `executionId`（同 jobId 的字符规则）。用 zod，与现有请求校验同一套。`jobId` 由平台生成（`managed-node-scheduling`），引擎只校验不生成。

### D3 直接调用 `Worker.execute`，不经过队列与 Worker 池

串行由作业运行器的 `for` 循环保证。`Orchestrator.createRecord` 与 `Orchestrator.reportFileName` 抽为导出的纯函数，作业运行器在每条用例前调用它们（报告文件名规则与 HTTP 模式保持一致）。`Worker` 的收尾逻辑自带异常处理，作业运行器再包一层 `try/catch`，保证一条用例的意外不会中断后续。

### D4 退出码

| 退出码 | 含义 |
|---|---|
| 0 | 所有用例到达终态，合并成功或未配置合并 |
| 2 | 作业文件无效、合并失败、未捕获异常 |
| 1 | Node 进程异常退出（未捕获的致命错误） |

用例失败不算作业失败：平台通过每条用例的结果回调感知成败，退出码只表达"作业流程是否完整"。

### D5 合并报告的文件名映射

现状里合并器按 `executionId` 找文件，而写盘名是 `reportFileName`，两者是否一致没有代码保证。处理方式分两步：

1. 实施时先在 HTTP 模式下实测一次批量合并，确认现状是否正常；
2. 给 `mergeReports` 增加可选参数 `reportFileNames: Record<executionId, fileName>`，作业运行器显式传入映射；不传时行为不变（HTTP 路径不受影响）。

合并结果以 `merge.reportId` 作为报告 ID 调用 `reportManager.uploadReportFile` 上传，ID 由平台指定（`batch-<batchId>`），平台不需要靠约定猜测。

### D6 Chrome 用 Google Chrome 稳定版，不改启动代码的 `channel`

镜像里安装 Google Chrome 稳定版，代码保持 `channel: 'chrome'`，与自建执行机行为一致。
备选：改用 Playwright 自带的 Chromium —— 需要改三处启动代码，且与自建执行机的浏览器不一致，报告截图与元素定位可能出现细微差异。

### D7 `CHROMIUM_SANDBOX` 开关

容器内以非 root 运行且没有 `SYS_ADMIN`，Chromium 沙箱无法启用。新增环境变量 `CHROMIUM_SANDBOX`（`config.ts`，默认 `true`），三处启动传 `chromiumSandbox: config.CHROMIUM_SANDBOX`。自建执行机不设置该变量，行为不变。

### D8 下载目录在每条用例前清空

`midscene_run/downloads` 是进程级共享目录，作业内多条用例会累积。作业运行器在每条用例开始前 `rm -rf` 其内容后重建。HTTP 模式不改（并发执行时清空会误删别的用例的文件）。

### D9 镜像构建

```
阶段 1  node:20-bookworm-slim：corepack pnpm install（仅生产依赖，可配 NPM_REGISTRY）→ tsc
阶段 2  node:20-bookworm-slim：拷贝 dist 与 node_modules；
        安装 Google Chrome 稳定版 deb（可配 CHROME_DEB_URL）与 fonts-noto-cjk；
        清理 apt 缓存；创建非 root 用户 stp；TZ=Asia/Shanghai、LANG=zh_CN.UTF-8
```

- `.dockerignore` 排除 `node_modules`、`dist`、`.env*`、`reports`、`midscene_run`、`tests`。
- 镜像 tag 取构建参数 `IMAGE_TAG`，默认 `dev`。
- `WORKDIR /app`，`REPORT_DIR` 用容器内可写路径。
- `package.json`：`start` 改为 `node dist/index.js`；新增 `start:win`（保留 `chcp 65001`）与 `job`（`node dist/job-main.js`）。

## Risks / Trade-offs

- [镜像体积大（Chrome 与中日韩字体）] → 只装 `fonts-noto-cjk` 不装 extra；清理 apt 与 pnpm 缓存；节点常驻镜像，拉取次数少。
- [构建机需要访问 npm 源与 Google apt 源] → 三个地址都做成构建参数，内网走镜像源；若内网无法访问 Google，退路是把 deb 放到内网制品库并在文档说明。
- [冷启动：每次作业多出容器启动、Node 启动、Chrome 拉起的时间] → 已确认可接受；实测数据写入验证证据。
- [作业内串行使长计划耗时增加] → 最大运行时长由平台按用例数计算（见 `managed-node-scheduling`）。
- [容器时区或语言影响日期类断言与报告时间] → 镜像固定 `TZ` 与 `LANG`。
- [合并器文件名映射现状不明] → 见 D5，先实测再改。

## Migration Plan

1. 合入后 HTTP 模式默认入口不变，自建执行机重新构建即可，无行为变化。
2. 构建并推送镜像到内网仓库；手动用 `docker run -e … -v ./job:/stp/job:ro <镜像> npm run job` 跑一个含两条用例的作业做冒烟。
3. 回滚：不发布镜像即可，代码回滚不影响 HTTP 模式。

## 单测落点

- 引擎 Vitest：作业文件校验（合法 / 缺 jobId / items 为空 / executionId 非法）、退出码判定、`items[]` 到 `QueueTask` 的映射（`executionId` 不被覆盖）、下载目录清空（临时目录）。
