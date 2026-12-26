# 验收用例：planning-vision-model-split

> 单测位置：后端 `platform-service/src/test/java/com/smarttesting/platform/`（`controller/AiConfigControllerTest`、`service/AiConfigServiceTest`、`service/JobQueueServiceTest`）；引擎 `execute-service/test/execution-model.test.ts`。

## 单元测试

| 编号 | 用例 | 预期 | 覆盖点 |
|---|---|---|---|
| U1 | 仅配置执行规划模型时解析执行模型 | 基础四项与规划模型一致；视觉四项为 null | `AiConfigService.toExecutionModel` |
| U2 | 仅配置视觉识别模型时解析执行模型 | 基础四项与视觉四项都为视觉模型配置（执行规划未配置时使用视觉模型） | 同上 |
| U3 | 同时配置两组时解析执行模型 | 基础四项为执行规划模型；视觉四项为视觉识别模型 | 同上 |
| U4 | 两组都未配置时解析执行模型 | 返回 null（不下发） | 同上 |
| U5 | GET 读取配置 | `apiKey`、`execApiKey`、`visionApiKey` 均明文返回（便于复制），其余字段原样返回 | `AiConfigController.getConfig` |
| U6 | 保存配置、密钥字段留空 | 沿用库中对应旧密钥；兼容旧版前端回传脱敏占位 `****xxxx` 不覆盖真实密钥 | `AiConfigController.updateConfig` |
| U7 | `visionModelName` 传空串 | 视觉四项全部清空 | 同上 |
| U8 | 未配置执行规划模型时单独配置视觉识别模型 | 保存成功（不依赖规划模型），视觉四项写入 | 同上 |
| U9 | 视觉识别模型缺密钥（无旧值） | 400 `缺少视觉识别模型密钥`，不写库 | 同上 |
| U10 | 视觉识别模型缺 Base URL | 400 `缺少视觉识别模型 Base URL`，不写库 | 同上 |
| U11 | 清空执行规划模型且未传视觉模型名称 | 执行规划清空；视觉字段不更新（库中视觉模型保留） | 同上 |
| U12 | 清空执行规划模型同时更新视觉识别模型 | 保存成功，执行规划清空、视觉模型更新 | 同上 |
| U13 | 请求不带视觉模型名称 | 不修改已有视觉识别模型配置 | 同上 |
| U14 | 作业容器环境变量映射（规划+视觉） | 默认槽位 `MIDSCENE_MODEL_*` 与 `MIDSCENE_INSIGHT_MODEL_*` 用视觉模型（Locate 走默认槽位）；规划槽位 `MIDSCENE_PLANNING_MODEL_*` 用执行规划模型 | `JobQueueService.buildEnv` |
| U15 | 作业容器环境变量映射（仅视觉模型载荷） | 默认/规划/视觉槽位环境变量均为视觉模型 | 同上 |
| U16 | 作业容器环境变量映射（未配置视觉模型） | 默认与规划槽位为执行规划模型；不写入 `MIDSCENE_INSIGHT_MODEL_*` | 同上 |
| U17 | 引擎应用仅基础/规划模型 | 写默认+planning 共 8 个变量，insight 恢复执行端自身配置 | `applyExecutionModel` |
| U18 | 引擎应用规划模型 + 视觉模型 | 默认槽位与 insight 槽位为视觉模型（视觉定位用视觉模型），planning 槽位为执行规划模型；共 12 个变量 | 同上 |
| U19 | 基础模型或视觉模型缺 Base URL/模型名 | 不写对应独立槽位变量，恢复执行端自身配置（视觉缺失时默认槽位用基础四项） | 同上 |
| U20 | 未下发执行模型 | 三组共 12 个变量全部恢复执行端自身配置，不沿用上次下发值 | 同上 |
| U21 | `executionModel` 队列任务透传 | 含视觉四项的对象从用例输入带到队列任务 | `toQueueTask` |

## 手工/部署后验证（本次按项目完成定义不执行 E2E，由部署后人工验证）

| 编号 | 步骤 | 预期 |
|---|---|---|
| M1 | 打开参数设置页，查看三个 API Key 输入框 | 已保存的密钥明文显示，可直接选中复制；留空保存不覆盖原 key |
| M2 | 只填写视觉识别模型并保存 | 保存成功；刷新后视觉区块回显 |
| M3 | 仅配置视觉识别模型后执行一条用例 | 请求基础四项与视觉四项均为视觉模型；引擎默认/planning/insight 槽位均为视觉模型 |
| M4 | 视觉模型配千问、执行规划模型配 deepseek 后执行一条用例 | 引擎 `MIDSCENE_MODEL_*`、`MIDSCENE_INSIGHT_MODEL_*` 为千问，`MIDSCENE_PLANNING_MODEL_*` 为 deepseek；Midscene 报告的任务规划走 deepseek、视觉定位（Locate）走千问 |
| M5 | 清空执行规划模型名称并保存 | 保存成功，视觉模型保留；再次执行时基础/规划/视觉槽位回到视觉模型 |
| M6 | 清空视觉识别模型名称并保存 | 视觉四项清空；仅剩执行规划模型时默认与规划槽位用规划模型 |
| M7 | 视觉模型缺少 Base URL 或 API Key 时保存 | 前端提示缺 Base URL；缺密钥由后端返回 400 |
| M8 | 平台节点（容器作业模式）执行视觉千问 + 规划 deepseek 的用例 | 作业容器环境变量中默认/insight 为千问、planning 为 deepseek，执行成功 |
