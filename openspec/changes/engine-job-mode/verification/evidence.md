# 验证证据：engine-job-mode

> 记录时间：2026-12-14。环境：Windows 本机，Node v24.13.1（开发与单测），Docker Desktop（镜像构建与冒烟）。

## 1. 编译与单元测试

| 检查项 | 命令 | 结果 |
|---|---|---|
| 类型检查与构建 | `cd execute-service; npx tsc`、`npm run build` | 退出码均为 0 |
| 单元测试 | `node node_modules/vitest/vitest.mjs run test tests` | 新增用例全部通过：`test/job-schema.test.ts` 6 条、`test/job-runner.test.ts` 9 条 |

red-green 过程：先写两份测试，运行失败（`src/job/schema.js` 等模块不存在），实现后通过。

既有失败（与本次改动无关，改动前即存在，未在本次处理）：

| 测试文件 | 现象 | 原因 |
|---|---|---|
| `tests/logger.test.ts` | 4 条失败：`DailyLogStream is not a constructor`、`pruneOldLogs is not a function` | 测试引用了 `src/utils/logger.ts` 中不存在的导出 |
| `dist/tests/placeholder.test.js` | 2 条失败 | `dist/` 目录里残留过期的编译产物，被测试运行器当作测试文件执行 |

因此 `npx vitest run` 的整体退出码非 0，不能据此判定本次改动失败。

## 2. 作业入口的手工验证

| 检查项 | 操作 | 结果 |
|---|---|---|
| 非法作业文件（任务 1.4） | `STP_JOB_DIR=<临时目录>` 下放入 `{"jobId":"a/b","items":[]}`，运行 `node dist/job-main.js` | 退出码 2；日志为"作业文件校验失败"，错误信息列出 `jobId` 非法与 `items` 为空；未执行任何用例 |
| 带 BOM 的作业文件 | 同上，文件由 PowerShell 写入（带 UTF-8 BOM） | 处理 BOM 后正常进入校验（已修复：读取时去掉 BOM） |
| 缺少有效 `REPORT_UPLOAD_TOKEN`（任务 3.4） | `REPORT_UPLOAD_TOKEN=short node dist/job-main.js` | 退出码 1，标准错误输出"环境变量配置错误"，未读取作业文件 |

## 3. 镜像

构建命令（本机无法直连 Docker Hub 与 Debian 默认源，使用了镜像源）：

```powershell
docker build `
  --build-arg BASE_IMAGE=docker.m.daocloud.io/library/node:20-bookworm-slim `
  --build-arg APT_MIRROR=http://mirrors.tuna.tsinghua.edu.cn/debian `
  --build-arg APT_SECURITY_MIRROR=http://mirrors.tuna.tsinghua.edu.cn/debian-security `
  -t stp/execute:dev .
```

| 检查项 | 命令 | 结果 |
|---|---|---|
| 镜像构建（任务 3.2） | 上面的命令 | 成功，`stp/execute:dev`，2.15GB |
| 镜像内不含 `.env`（任务 3.2） | `docker run --rm stp/execute:dev ls -a /app` | 仅 `dist`、`midscene_run`、`node_modules`、`package.json` |
| 非 root 运行（任务 3.3） | `docker run --rm stp/execute:dev id` | `uid=1000(node) gid=1000(node)` |
| Google Chrome 稳定版（任务 3.3） | `docker run --rm stp/execute:dev google-chrome --version` | `Google Chrome 159.0.8154.58` |
| 中文字体（任务 3.3） | `docker run --rm stp/execute:dev fc-list :lang=zh` | 有输出，共 30 条（Noto CJK） |
| Node 版本 | `docker run --rm stp/execute:dev node --version` | `v20.20.2` |
| 容器内 `npm start`（任务 3.1） | `docker run -d -e REPORT_UPLOAD_TOKEN=<32 位以上> stp/execute:dev npm start`，容器内请求 `/health` | `{"status":"ok",...}`，日志显示 `CHROMIUM_SANDBOX:false` 生效 |

构建过程中的两处调整（已写入 `Dockerfile`）：

- 基础镜像 `node:20-bookworm-slim` 自带 uid 1000 的 `node` 用户，直接使用它，没有新建 `stp` 用户。
- 新增 `APT_MIRROR` / `APT_SECURITY_MIRROR` 两个构建参数，并给 apt 加了自动重试。

## 4. HTTP 模式回归（任务 2.1、4.5）

环境：宿主机 `node dist/index.js`（端口 3001，读取 `execute-service/.env`），平台 `localhost:8081`，临时下载页 `localhost:18080`（页面含一个指向 `hello.txt` 的下载链接，响应头为附件下载）。

| 检查项 | 操作 | 结果 |
|---|---|---|
| 单条执行（成功） | `POST /execute/async`，NLP：打开下载页并断言标题包含"下载测试页" | 状态 `completed`，报告已上传，平台报告记录状态 `SUCCESS` |
| 单条执行（断言失败） | `POST /execute/async`，NLP：断言页面包含不存在的文字 | 状态 `failed`，错误信息"页面未包含…断言失败"，报告已上传，平台报告记录状态 `FAILED` |
| 批量合并 | `POST /execute/merge-reports`，`executionIds` 为上面两条 | HTTP 400，`{"success":false,"error":"没有可合并的报告文件"}` |

批量合并失败的原因：`BatchReportMerger.mergeReports` 在未传 `reportFileNames` 时按 `<executionId>.html` 查找报告，而报告实际写盘为 `<用例名>-<时间戳>.html`（本次为 `ok-20261214080517.html`、`fail-20261214081019.html`）。`git show HEAD:execute-service/src/reports/merge.ts` 中同样是 `getReportPath(executionId)`，HEAD 的 `Orchestrator.reportFileName` 也已按"用例名-时间戳"命名，因此这是改动前就存在的问题。作业模式传入了文件名映射，不受影响。本次未修改该问题，已在汇报中说明。

验证脚本中的一处失误（与引擎无关）：成功状态的实际值为 `completed`，脚本首轮的终态列表漏了它，轮询到超时才结束；两条执行本身的耗时分别为 10.7 秒与 19.8 秒。

另外观察到既有行为：NLP 中写"断言页面包含"文件下载测试""时，"断言…文件"被文件断言的判定规则命中，报"断言文件步骤缺少目标"而失败；改用不含"文件"二字的文案后正常。

## 5. 作业冒烟（任务 4.2–4.4）

运行方式：直接用镜像启动作业容器（与 agent 拉起作业容器的命令一致），作业目录以只读方式挂载到 `/stp/job`，平台地址通过 `host.docker.internal:8081` 访问。

```powershell
docker run --name stp-job3 --env-file .env `
  -e PLATFORM_BASE_URL=http://host.docker.internal:8081 `
  -e PLATFORM_REPORT_UPLOAD_URL=http://host.docker.internal:8081/api/platform/internal/reports `
  -e PLATFORM_CALLBACK_URL=http://host.docker.internal:8081/api/platform/callback/execution-result `
  -e PLATFORM_REPORT_PUBLIC_BASE_URL=http://host.docker.internal:8081/api/platform/reports/content `
  -e STP_JOB_DIR=/stp/job -v C:\stp-jobs\job3:/stp/job:ro,z `
  stp/execute:dev npm run job
```

作业 `job3`：两条 YAML 模式用例加 `merge: { reportId: "batch-job3", batchName: "job3-batch" }`。

| 用例 | 内容 | 结果 |
|---|---|---|
| `job3-item1` | `downloadFile: 下载文件`，随后 `assertFile: hello.txt`（内容包含指定文字） | 平台收到回调 `SUCCESS`，单报告上传成功（平台报告 ID 291） |
| `job3-item2` | 仅 `assertFile: hello.txt`（与上一条相同的内容断言） | 平台收到回调 `FAILED`，错误信息 `assertFile 文件不存在: /app/midscene_run/downloads/hello.txt`（平台报告 ID 292） |

| 检查项 | 结果 |
|---|---|
| 退出码（任务 4.2） | `docker inspect` 显示 `ExitCode=0`；日志末尾"作业流程完整" |
| 两条回调与两份单报告（任务 4.2） | 两条回调均到达平台。单报告：`job3-item1` 上传成功；`job3-item2` 在执行到任何大模型步骤前就因文件不存在失败，Midscene 没有生成报告文件，引擎未上传单报告（日志"报告文件不存在，跳过合并"），平台为它生成了失败记录。在 HTTP 模式下同样会这样 |
| 合并报告（任务 4.3） | `appendedCount=1`，`PUT /api/platform/internal/reports/batch-job3` 返回 200，合并报告 ID 等于 `merge.reportId` |
| 下载目录清空（任务 4.4） | 第一条用例下载的文件在第一条用例内断言通过；第二条用例开始后对同一文件的断言报"文件不存在"，说明第二条开始前 `midscene_run/downloads` 已被清空 |
| 冷启动耗时（任务 4.2） | 容器 `StartedAt=08:17:46.225Z`，第一条"作业用例开始"日志为 `08:17:48.172Z`，约 1.9 秒；整批（两条用例加合并）13.5 秒 |
| 缓存与脚本回传 | 两条用例的 ID 在平台上不存在，缓存与脚本回传返回 404，仅记录告警，不影响结果 |

另一次尝试（作业 `job2`，两条 NLP 模式用例）：NLP 中的"下载文件""断言文件…"在当前引擎里直接交给大模型执行，没有走原生的下载与文件断言处理，两条都失败。这是既有的 NLP 模式行为，与作业模式无关，因此改用 YAML 原生步骤验证。该次作业同样退出码 0，合并报告 `batch-job2` 上传返回 200。

合并报告在平台上的访问：`GET /api/platform/reports/content/batch-job3` 返回 403。平台只允许访问 `reports` 表中有记录（`result` 以该 ID 结尾）的报告，而合并报告由引擎直接上传、平台尚未为其建记录。平台现有的批量执行是在合并后由 `BatchExecutionService` 建记录；作业模式下由谁建记录属于 `managed-node-scheduling` 的范围（`batch-finalization`）。

## 6. 尚未验证

| 项 | 说明 |
|---|---|
| 合并报告在平台上的查看 | 见第 5 节末尾，需要平台为合并报告建记录，留给 `managed-node-scheduling` |
| 用 agent 拉起的两条用例作业 | agent 拉起作业容器的路径已在 `node-agent` 变更中用一条用例验证；本次两条用例的作业由同一条镜像命令直接运行 |
