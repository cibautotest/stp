# 验收用例：execution-model-config

> 单测代码位置：后端 `platform-service/src/test/java/com/smarttesting/platform/`（`service/AiConfigServiceTest`、`controller/AiConfigControllerTest`、`service/CaseExecutionDefaultLoginTest`）；引擎 `execute-service/test/execution-model.test.ts`。

## 单元测试（red-green）

| 编号 | 用例 | 预期 | 覆盖点 |
|---|---|---|---|
| U1 | 未配置执行模型时解析 | 返回 null，执行请求不带 `executionModel` | `AiConfigService.resolveExecutionModel` |
| U2 | 已配置执行模型时解析 | 四个字段与配置一致 | 同上 |
| U3 | 保存：`execModelName` 为 null / 空串 / 非空且密钥为 null / 非空但无密钥 | 不改 / 清除整组 / 沿用旧密钥 / 400 | `AiConfigController` 保存逻辑 |
| U4 | `applyExecutionModel`：完整 / 缺字段 / 未下发 | 写入四个变量 / 缺的恢复为执行端自身配置 / 全部恢复为执行端自身配置 | 引擎 `core/execution-model.ts` |

## 接口与端到端验收

| 编号 | 步骤 | 预期 |
|---|---|---|
| A1 | AI 配置页填写执行模型（地址、密钥、`qwen3-vl-plus`、家族 `qwen3-vl`）并保存 | 保存成功，刷新后密钥显示为脱敏值 |
| A2 | 家族下拉中手填一个不在列表里的值并保存 | 保存成功 |
| A3 | 只改执行模型名称后保存，查库 | 执行模型密钥未变 |
| A4 | 清空执行模型名称后保存，查库 | 四个执行模型字段全部为空 |
| A5 | 配置执行模型后执行一条用例，查看引擎日志 | Midscene 使用的模型与下发的执行模型一致 |
| A6 | 清除执行模型后执行一条用例，抓取平台发往引擎的请求 | 请求体不含 `executionModel` |
| A7 | 自建执行机未升级（旧引擎）时下发带 `executionModel` 的请求 | 执行仍成功（旧引擎忽略未知字段）。没有实测：本机只有升级后的引擎 |
| A8 | 常驻的 HTTP 模式引擎：先用下发的模型执行一次，再清除平台的执行模型后执行 | 预期恢复为执行端自身的模型；实测仍使用上一次下发的模型（Midscene 在进程内缓存首次使用的模型配置），需要重启引擎。见 `evidence.md` 第 4 节 |
