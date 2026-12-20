# 验收用例：engine-job-mode

> 单测代码位置：引擎 `execute-service/test/`（`job-schema.test.ts` 覆盖 U1，`job-runner.test.ts` 覆盖 U2–U5，其中 U5 在"BatchReportMerger 文件名映射"一节）。

## 单元测试（red-green）

| 编号 | 用例 | 预期 | 覆盖点 |
|---|---|---|---|
| U1 | 作业文件：合法 / 缺 `jobId` / `items` 为空 / `executionId` 非法 | 通过 / 拒绝 / 拒绝 / 拒绝 | `src/job/schema.ts` |
| U2 | `items[]` 映射为队列任务 | `executionId` 来自作业文件，其余字段与 HTTP 模式一致 | `src/job/runner.ts` |
| U3 | 退出码判定：全部到终态 / 合并失败 / 文件无效 | 0 / 2 / 2 | `src/job/runner.ts` |
| U4 | 每条用例前清空下载目录（临时目录） | 目录存在且为空 | `src/job/runner.ts` |
| U5 | 合并：传文件名映射 / 不传 | 用映射 / 行为不变 | `src/reports/merge.ts` |

## 容器与端到端验收

| 编号 | 步骤 | 预期 |
|---|---|---|
| A1 | `docker build` 后检查镜像 | 以非 root 运行，`google-chrome --version` 有输出，`fc-list :lang=zh` 有中文字体，`/app` 下无 `.env` |
| A2 | 容器内 `npm start` | HTTP 模式正常启动并监听端口 |
| A3 | 不提供 `REPORT_UPLOAD_TOKEN`，以作业入口启动 | 立即报"环境变量配置错误"退出 |
| A4 | 用非法 `job.json` 启动作业 | 输出错误原因，退出码 2，无任何用例执行 |
| A5 | 跑一个含两条用例的作业（一条成功一条失败） | 平台收到两条结果回调与两份单报告，退出码 0；记录冷启动耗时 |
| A6 | 作业带 `merge` | 平台收到 ID 等于 `merge.reportId` 的合并报告 |
| A7 | 两条用例之间验证下载目录 | 第二条开始时 `midscene_run/downloads` 为空 |
| A8 | HTTP 模式回归：单条执行、批量执行并合并 | 与变更前一致 |
| A9 | 含中文的页面截图 | 截图中中文正常显示 |
