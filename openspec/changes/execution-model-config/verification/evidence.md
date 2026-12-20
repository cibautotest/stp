# 验证证据：execution-model-config

> 记录时间：2026-12-14。环境：Windows 本机；平台 `localhost:8081`（由 jar 启动）；执行引擎以 HTTP 模式运行在宿主机 `localhost:3001`。接口实测脚本与输出保存在 `logs/verify/`（`exec-model-api.js`、`exec-model-api.out`）。实测时写入平台的执行模型密钥取自执行引擎本机的 `.env`，测试结束后已清除平台上的执行模型配置。

## 1. 编译与单元测试

| 检查项 | 命令 | 结果 |
|---|---|---|
| 平台后端编译与单测 | `cd backend; mvn -q -pl platform-service -am test` | 退出码 0，全量 381 条通过 |
| 引擎类型检查与构建 | `cd execute-service; npx tsc`、`npm run build` | 退出码均为 0 |
| 引擎单测 | `node node_modules/vitest/vitest.mjs run test/execution-model.test.ts test/login-cache.test.ts test/worker-placeholder.test.ts test/job-runner.test.ts test/job-schema.test.ts` | 退出码 0，5 个文件 39 条通过（`execution-model.test.ts` 5 条） |
| 前端类型检查与打包 | `cd frontend; npx vue-tsc --noEmit`、`npx vite build --outDir ../logs/verify/frontend-dist-check --emptyOutDir false` | 退出码均为 0（`✓ built in 26.16s`） |
| 迁移脚本 | `V20261214.3__split_ai_execution_model.sql` | 平台启动时由 Flyway 自动执行：`Migrating schema uitest to version "20261214.3 - split ai execution model"`，`Successfully applied 1 migration` |

前端打包说明：`npm run build` 中的类型检查通过后，打包工具在清空 `dist` 目录时被本机沙箱拦截（不允许删除该目录），因此改为输出到一个新的临时目录完成打包验证，验证后已删除临时目录。正式生成 `dist` 需要在沙箱之外执行一次 `npm run build`。

新增与改动的后端单测：

| 测试类 | 用例 |
|---|---|
| `AiConfigServiceTest` | 已配置时得到四项齐全的执行模型；名称为空或没有配置行时返回 null |
| `AiConfigControllerTest` | GET 对执行模型密钥脱敏；只改名称时沿用旧密钥；名称传空串时清空四个字段；缺少密钥返回 400 且不写库；请求不带执行模型字段时不修改已有配置 |
| `CaseExecutionDefaultLoginTest` | 平台配置了执行模型时执行请求带 `executionModel`；未配置时不带 |

受影响的既有测试：`CaseExecutionService`、`CreateAndExecuteService` 组装执行请求时新增了读取 AI 配置的调用，`CaseExecutionParameterTest`、`CaseExecutionServiceTest`、`CreateAndExecutePageDataTest` 三个测试类补充了对应的模拟对象，原有断言没有改动。

引擎单测（`test/execution-model.test.ts`）：下发四项时写入四个环境变量；缺字段时对应变量恢复为执行端自身配置；未下发时全部恢复为执行端自身配置（不沿用上一次下发的值）；执行端自身没有某个变量时恢复为不存在；`executionModel` 从用例输入带到队列任务。

## 2. 接口实测（AI 配置）

| 步骤 | 请求 | 结果 |
|---|---|---|
| 初始状态 | `GET /api/platform/config` | 四个执行模型字段为空 |
| 填了名称但没有密钥 | `PUT /api/platform/config`，`execModelName` 非空、`execApiKey` 为空 | 400，`{"error":"缺少执行模型密钥"}` |
| 完整保存 | `execModelFamily` 填了一个不在常用列表里的值 `my-custom-family` | 200；`GET /config` 返回 `execApiKey` 为 `****` 加末 4 位，`execModelFamily` 为 `my-custom-family` |
| 只改名称 | `execModelName` 改为 `qwen3-vl-plus-renamed`，`execApiKey` 留空 | 200；`GET /config` 的 `execModelName` 为新名称，`execApiKey` 的脱敏值与上一步相同（密钥未变） |
| 清除 | `execModelName` 传空串 | 200；`GET /config` 的四个执行模型字段均为空串 |

## 3. 接口实测（执行下发）

| 步骤 | 结果 |
|---|---|
| 配置了执行模型（名称为不存在的 `qwen3-vl-plus-renamed`）后执行一条用例 | 引擎日志：`已应用平台下发的执行模型`，写入了 `MIDSCENE_MODEL_BASE_URL / API_KEY / NAME / FAMILY` 四个变量，`modelName` 为 `qwen3-vl-plus-renamed`；随后登录阶段报 `failed to call AI model service (qwen3-vl-plus-renamed)`，执行失败。这说明执行确实使用了下发的模型，而不是引擎自身配置的模型 |
| 清除执行模型后再执行 | 引擎日志没有"已应用平台下发的执行模型"的记录，说明平台下发的请求不含 `executionModel`。但这次执行仍然失败，原因见下一节 |

## 4. 发现的限制：常驻的引擎不会恢复自身的模型

现象：在同一个引擎进程里，先用下发的模型执行过一次，之后平台清除执行模型再执行，引擎仍然使用上一次下发的模型（日志里仍是 `qwen3-vl-plus-renamed`）。

原因：Midscene（1.12.2）在进程内第一次使用模型时读取环境变量并缓存模型配置，之后不再重新读取。它提供的运行时覆盖方法已被标记为废弃，而且承载它的对象没有对外导出；设计 D4 提到的"在 Agent 构造选项里传模型配置"在当前版本的封装里也没有暴露。

本次的处理：引擎会记住启动时自身的模型配置，未收到执行模型时把环境变量恢复为这份配置（单测通过）。这能保证环境变量是正确的，但不能让 Midscene 重新读取缓存。因此：

| 运行方式 | 下发执行模型的效果 |
|---|---|
| 每次执行一个新进程（纳管节点上的作业容器，本变更的目标场景） | 完全有效 |
| 常驻的 HTTP 模式引擎（自建执行机） | 引擎启动后第一次使用模型时按当时的下发内容生效；之后平台修改或清除执行模型，需要重启引擎才生效 |

设计 D4 原先只考虑了"所有执行下发内容相同"的情况，没有覆盖"先下发、后清除"。要彻底解决，需要让每个 Agent 单独携带模型配置（依赖 Midscene 版本）或升级 Midscene，属于后续工作。

## 5. 尚未验证

| 项 | 说明 |
|---|---|
| 配置页在浏览器中的显示与操作 | 只做了类型检查和打包验证，没有打开页面逐项检查 |
| 旧引擎收到带 `executionModel` 的请求 | 本机只有升级后的引擎，没有实测"旧引擎忽略未知字段" |
| 纳管节点容器内应用下发的模型 | 等平台能派发作业后在容器里复测 |
