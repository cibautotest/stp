# 验收结论：engine-job-mode

> 记录时间：2026-12-14。环境：Windows 本机，Docker Desktop，本地平台 `localhost:8081`。详细现象见 `evidence.md`。

## 结论

本变更的验收用例全部执行完毕，作业模式可以用镜像运行：读取作业文件、按顺序执行多条用例、每条用例前清空下载目录、合并报告并上传到平台、以退出码表示结果。可以进入归档流程。

有两项与作业模式无关、但在验证中发现的问题，没有在本变更中处理，需要另行决定：

1. HTTP 模式的 `/execute/merge-reports` 在改动前就不能成功（按 `executionId` 找报告文件，而报告按"用例名-时间戳"命名）。
2. 合并报告上传后，平台没有为它建 `reports` 记录，因此在平台上打开会返回 403。作业模式下由平台建记录属于 `managed-node-scheduling`（`batch-finalization`）的范围。

## 逐项结果

| 编号 | 用例 | 结果 | 依据 |
|---|---|---|---|
| U1 | 作业文件校验（合法 / 缺 `jobId` / `items` 为空 / `executionId` 非法） | 通过 | `test/job-schema.test.ts`，6 条 |
| U2 | `items[]` 映射为队列任务 | 通过 | `test/job-runner.test.ts` |
| U3 | 退出码判定（0 / 2 / 2） | 通过 | `test/job-runner.test.ts` |
| U4 | 每条用例前清空下载目录 | 通过 | `test/job-runner.test.ts`；另见 A7 |
| U5 | 合并：文件名映射优先，不传时行为不变 | 通过 | `test/job-runner.test.ts`"BatchReportMerger 文件名映射" |
| A1 | 镜像检查：非 root、Chrome、中文字体、无 `.env` | 通过 | `evidence.md` 第 3 节 |
| A2 | 容器内 `npm start` | 通过 | `/health` 返回 `status: ok` |
| A3 | 缺少 `REPORT_UPLOAD_TOKEN` 启动作业入口 | 通过 | 退出码 1，"环境变量配置错误" |
| A4 | 非法 `job.json` | 通过 | 退出码 2，未执行用例 |
| A5 | 两条用例的作业（一条成功一条失败） | 通过 | 作业 `job3`：回调 `SUCCESS`、`FAILED` 各一条，容器退出码 0，冷启动约 1.9 秒 |
| A6 | 作业带 `merge` | 通过 | 合并报告以 `merge.reportId`（`batch-job3`）上传，平台返回 200 |
| A7 | 两条用例之间下载目录为空 | 通过 | 第二条用例对第一条下载的文件断言，报"文件不存在" |
| A8 | HTTP 模式回归 | 通过（有既有缺陷） | 单条执行成功与失败两种结果均与变更前一致；批量合并失败，原因是改动前就存在的文件名查找问题 |
| A9 | 含中文的页面截图 | 通过 | 作业 `job3` 的用例页面上有中文（"文件下载测试""下载文件"），大模型正确识别并点击，用例一成功 |

## 单元测试与构建

| 命令 | 结果 |
|---|---|
| `npx tsc` | 退出码 0 |
| `npm run build` | 退出码 0 |
| 新增单测（`test/job-schema.test.ts`、`test/job-runner.test.ts`） | 15 条全部通过 |
| `npx vitest run`（全量） | 退出码非 0：`tests/logger.test.ts` 4 条、`dist/tests/placeholder.test.js` 2 条失败，均为改动前已存在的问题 |

## 未验证

| 项 | 说明 |
|---|---|
| 用 agent 拉起的两条用例作业 | agent 拉起作业容器的路径在 `node-agent` 变更中用一条用例验证过；本次两条用例的作业用同一条镜像命令直接运行 |
| Linux 节点上的运行 | 镜像只在 Docker Desktop 上运行过，迁入内网节点前需要在红帽 7 上复测 |
