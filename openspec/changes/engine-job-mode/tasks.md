# 任务清单：engine-job-mode

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 引擎：作业入口

- [x] 1.1 新增 `src/job/schema.ts`（zod：`jobId` + `items[]` + 可选 `merge`，`items[]` 复用 `executeAsyncSchema` 并叠加 `executionId`）；Vitest 覆盖合法 / 缺 `jobId` / `items` 为空 / `executionId` 非法
- [x] 1.2 把 `Orchestrator.createRecord` 与 `Orchestrator.reportFileName` 抽为导出的纯函数，HTTP 路径改用；`cd execute-service; npx tsc` 退出码 0
- [x] 1.3 新增 `src/job/runner.ts`：按顺序对每条用例"清空下载目录 → 建记录 → `worker.execute`"，单条意外不中断后续；Vitest 覆盖退出码判定与 `items[]` 到 `QueueTask` 的映射
- [x] 1.4 新增 `src/job-main.ts` 与 `package.json` 的 `job` 脚本：读取 `${STP_JOB_DIR}/job.json`，校验失败以退出码 2 结束且不执行用例；手工运行一个非法作业文件确认退出码为 2
- [x] 1.5 `config.ts` 新增 `CHROMIUM_SANDBOX`（默认 `true`），三处浏览器启动传 `chromiumSandbox`；未设置变量时行为不变

## 2. 引擎：合并报告

- [x] 2.1 在 HTTP 模式下实测一次批量合并，把结果（成功或失败的现象）记录到 `verification/evidence.md`（实测失败：`/execute/merge-reports` 按 `executionId` 找报告文件，而报告以 `<用例名>-<时间戳>.html` 写盘，改动前即如此；属既有缺陷，本变更未修改）
- [x] 2.2 `BatchReportMerger.mergeReports` 增加可选 `reportFileNames` 映射，作业运行器传入并以 `merge.reportId` 上传；Vitest 覆盖"映射优先、不传时行为不变"

## 3. 镜像与脚本

- [x] 3.1 `package.json`：`start` 去掉 `chcp`，新增 `start:win`；在 Linux 容器内 `npm start` 启动成功
- [x] 3.2 新增 `Dockerfile`（多阶段、可配 `NPM_REGISTRY` / `CHROME_DEB_URL` / `IMAGE_TAG`）与 `.dockerignore`；`docker build` 成功，`docker run --rm <镜像> ls -a /app` 输出中不存在 `.env`
- [x] 3.3 镜像以非 root 用户运行，含 Google Chrome 稳定版与 `fonts-noto-cjk`；`docker run --rm <镜像> google-chrome --version` 与 `fc-list :lang=zh | head` 均有输出
- [x] 3.4 缺少 `REPORT_UPLOAD_TOKEN` 启动作业入口时立即报"环境变量配置错误"退出

## 4. 验证与交付

- [x] 4.1 `npx tsc`、`npm run build` 退出码均为 0；`npx vitest run` 新增 15 条用例全部通过，整体退出码非 0 由既有的 `tests/logger.test.ts` 与 `dist/tests` 残留产物导致（见 `verification/evidence.md`）
- [x] 4.2 冒烟：用镜像跑一个含两条用例的作业（指向本地平台），平台收到两条结果回调与两份单报告；容器退出码为 0；记录冷启动耗时（容器启动到第一条用例开始）
- [x] 4.3 冒烟：作业带 `merge`，平台收到 ID 为 `merge.reportId` 的合并报告
- [x] 4.4 冒烟：第一条用例触发文件下载，确认第二条用例开始时 `midscene_run/downloads` 为空（用 YAML 原生步骤 `downloadFile` / `assertFile` 验证）
- [x] 4.5 回归：HTTP 模式下 `/execute/async` 单条执行与批量合并行为不变
- [x] 4.6 按 `verification/test-cases.md` 跑完全部验收用例，结论写入 `verification/report.md`
