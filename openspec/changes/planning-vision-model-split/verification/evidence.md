# 验证证据：planning-vision-model-split

> 记录时间：2026-12-23。环境：Windows 本机，Git Bash 沙箱。按 AGENTS.md 完成定义，本次只做编译、类型检查与基础单测，不启动服务做 API/E2E 实测。

## 1. 编译与单测

| 检查项 | 命令 | 结果 |
|---|---|---|
| 后端相关单测 | `cd backend/platform-service && mvn -q -DforkCount=0 -Dtest=AiConfigControllerTest,AiConfigServiceTest,JobQueueServiceTest test` | 退出码 0；`AiConfigControllerTest` 19、`AiConfigServiceTest` 5、`JobQueueServiceTest` 12，共 36 条通过 |
| 引擎类型检查与构建 | `cd execute-service && npx tsc --noEmit && npx tsc` | 退出码均为 0（`dist` 已重建，属 gitignore） |
| 引擎模型单测 | `cd execute-service && npx vitest run test/execution-model.test.ts` | 7 条全部通过 |
| 引擎全量单测（上一轮） | `cd execute-service && npx vitest run` | 23 个测试文件 / 201 条通过；仅 `tests/logger.test.ts` 4 条失败（`pruneOldLogs is not a function`），该文件与 `src/utils/logger.ts` 未改动，属既有问题；本轮仅改 `execution-model.ts` 且对应 7 条单测已重跑通过 |
| 前端类型检查 | `cd frontend && npx vue-tsc --noEmit` | 退出码 0 |

说明：默认 fork 模式的 `mvn ... test` 会被沙箱阻止 Surefire 调用 `WMIC.exe` 导致进程退出码异常；改用 `-DforkCount=0` 后退出码为 0。前端无 lint 脚本，以 `vue-tsc --noEmit` 为准。

## 2. 视觉定位走 deepseek 的根因与修复

排查 `@midscene/core@1.12.2` 实际调用：

- `agent/task-builder.mjs` 的 `createLocateTask` 执行 `this.service.locate(..., defaultModel, ...)`：**Locate 视觉定位使用默认模型槽位 `MIDSCENE_MODEL_*`**；
- `agent/insight.mjs` 的 `aiQuery / aiAssert / aiWaitFor` 使用 `insight` 槽位 `MIDSCENE_INSIGHT_MODEL_*`；
- `agent/agent.mjs` 的 `aiAct / aiTap / aiLocate` 规划使用 `planning` 槽位 `MIDSCENE_PLANNING_MODEL_*`。

修复前把执行规划模型写入默认槽位（`MIDSCENE_MODEL_*`）并同时写 `MIDSCENE_PLANNING_MODEL_*`，视觉模型只写 `MIDSCENE_INSIGHT_MODEL_*`，因此 Locate 走了 deepseek。修复后：
- 视觉模型（vision*）写入默认槽位 `MIDSCENE_MODEL_*`（Locate 视觉定位）与 `MIDSCENE_INSIGHT_MODEL_*`（aiQuery/aiAssert/aiWaitFor）；
- 执行规划模型（基础四项）只写入 `MIDSCENE_PLANNING_MODEL_*`；未配置/不完整时 Midscene 规划回退默认槽位（视觉模型）；
- 平台节点容器 `JobQueueService.buildEnv` 与引擎 `applyExecutionModel` 规则一致。

## 3. 单测覆盖明细

- `AiConfigServiceTest`：仅规划模型解析；仅视觉模型解析（基础四项与视觉四项均取视觉模型）；同时配置时基础取规划、视觉取视觉；都未配置返回 null；平台节点生成模型回退。
- `AiConfigControllerTest`：GET 明文返回 `apiKey / execApiKey / visionApiKey`；空白或旧脱敏占位保存时保留原 key；视觉名称空串清空四项；未配置规划模型时单独配置视觉模型成功；视觉缺密钥 400；视觉缺 Base URL 400；清空规划不联动视觉；清空规划同时更新视觉允许；既有执行规划模型测试保持通过。
- `JobQueueServiceTest`：同时配置时 `MIDSCENE_MODEL_*` 与 `MIDSCENE_INSIGHT_MODEL_*` 为视觉模型、`MIDSCENE_PLANNING_MODEL_*` 为执行规划模型；仅视觉模型载荷时三组均为视觉模型；未配置视觉模型时不写 insight 变量。
- `execution-model.test.ts`：仅基础模型写默认+planning；规划+视觉同时下发时默认与 insight 为视觉模型、planning 为规划模型；缺字段恢复执行端自身配置；未下发三组全部恢复；队列任务透传视觉字段。

## 4. 迁移脚本

- 新增 `backend/platform-service/src/main/resources/sql/V20261223.2__add_ai_vision_model_config.sql`（UTF-8 无 BOM，771 字节），版本号 `20261223.2` 大于仓库已有最大版本 `20261223.1`，由平台启动时 Flyway 自动执行；本次未启动平台，未在本地库实际执行。

## 5. 未执行项

- 按 AGENTS.md 完成定义，未启动平台/前端/执行引擎做接口与浏览器验收（M1–M8 见 `test-cases.md`，留待部署后人工验证）。
- 未构建/推送执行镜像（交付说明中给出评估结论与步骤）。
