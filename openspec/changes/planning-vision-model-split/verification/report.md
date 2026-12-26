# 验收结论：planning-vision-model-split

> 记录时间：2026-12-23。依据 `evidence.md`。

## 结论

已完成"视觉识别模型优先、执行规划模型可选覆盖"的模型拆分，并完成两项后续调整：
1. 配置接口与参数设置页不再脱敏 API Key（`apiKey / execApiKey / visionApiKey` 明文回显，便于复制；空白保存/旧脱敏占位仍保留原 key）。
2. 修复"视觉定位走 deepseek"问题：Midscene 的 Locate 使用默认槽位；已改为视觉模型写默认槽位 `MIDSCENE_MODEL_*` 与 `MIDSCENE_INSIGHT_MODEL_*`，执行规划模型只写 `MIDSCENE_PLANNING_MODEL_*`（引擎与平台节点容器环境变量一致）。

后端 36 条相关单测、引擎 7 条模型单测、前端类型检查均通过；引擎全量 201 条单测通过（`tests/logger.test.ts` 4 条既有失败，与本次改动无关）。按项目完成定义未启动服务做接口/端到端实测（M1–M8 待部署后人工验证）。`execute-service/src` 运行时代码有改动，需要重建并发布执行镜像。

## 逐项结果

| 编号 | 用例 | 结果 | 依据 |
|---|---|---|---|
| U1–U4 | 解析执行模型（仅规划 / 仅视觉 / 两者分别 / 都未配置） | 通过 | `AiConfigServiceTest` |
| U5–U13 | API Key 明文读取、沿用、视觉模型独立配置与校验、清空不联动 | 通过 | `AiConfigControllerTest` |
| U14–U16 | 平台节点容器环境变量映射（视觉→默认+insight，规划→planning） | 通过 | `JobQueueServiceTest` |
| U17–U21 | 引擎环境变量映射与队列透传 | 通过 | `test/execution-model.test.ts` |
| M1–M8 | 页面/接口/执行链路人工验收（含千问视觉 + deepseek 规划实测） | 未执行（按规范不做 E2E） | AGENTS.md 完成定义 |

## 构建与单测

| 命令 | 结果 |
|---|---|
| 后端相关单测（`-DforkCount=0`） | 退出码 0，36 条通过（19 + 5 + 12） |
| 引擎 `npx tsc --noEmit` / `npx tsc` | 退出码 0 |
| 引擎 `npx vitest run test/execution-model.test.ts` | 7 条通过 |
| 引擎全量 `npx vitest run`（上一轮） | 201 条通过，`tests/logger.test.ts` 4 条既有失败 |
| 前端 `npx vue-tsc --noEmit` | 退出码 0 |

## 交付注意

- 迁移脚本随 platform-service 启动由 Flyway 自动执行，无需手工跑 SQL；后端/前端需重新部署新代码后，API Key 明文回显与前端复制能力才生效。
- 执行镜像评估：需要重建（视觉定位/规划槽位环境变量映射在 `execute-service/src/core/execution-model.ts` 与 `JobQueueService.buildEnv` 生效），需用新标签构建、推送/导入并发布到执行节点；本地执行机已通过 `npx tsc` 重建 `execute-service/dist`。
- 常驻 HTTP 模式执行引擎首次使用模型后会缓存 Midscene 模型配置，修改平台模型配置后需重启引擎；纳管节点每次执行新容器不受影响。
- 部署后需人工验证一次：视觉模型千问 + 执行规划模型 deepseek 执行用例，检查 Midscene 报告中 Locate 模型为千问、任务规划为 deepseek。
