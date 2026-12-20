# Design: case-execution-config

## 数据模型

`test_cases.execution_config` 存 JSON 字符串：

```json
{
  "dispatchMode": "LOCAL",
  "loginMethodId": "",
  "executionMode": "NLP",
  "headless": false,
  "deepLocate": true,
  "replanningCycleLimit": null,
  "params": {}
}
```

- `dispatchMode`：`LOCAL` 本地执行机 / `PLATFORM` 平台节点。
- `loginMethodId`：空串表示不登录（执行时显式覆盖用例绑定与环境默认账户）。
- `headless`：`false` 有头 / `true` 无头。
- 其余字段与现有执行请求语义一致。

## 默认值规则

- 存量用例 `execution_config` 为空或 JSON 非法时：`loginMethodId=""`、`executionMode="NLP"`、`headless=false`、`deepLocate=true`、`replanningCycleLimit=null`、`params={}`。
- `dispatchMode` 默认值：用户个人 `execute_service_url` 非空 → `LOCAL`，否则 `PLATFORM`。
- 默认值不自动落库；用户打开执行配置弹窗点击「保存配置」后才 PUT 写入 `execution_config`。

## 执行链路

- 前端详情页 `effectiveExecutionConfig` 由已保存配置合并默认值（并按 YAML / 录制脚本可用性回退 NLP）得到。
- 点击「执行」直接按 `effectiveExecutionConfig` 组装 `POST /api/platform/execute/cases/{id}`，不再弹出确认框；`loginMethodId` 空串保持透传（表示本次不登录）。
- 后端 `CaseExecutionService` 解析 `execution_config`，与本次显式选项合并（显式优先），未显式传入时取配置值；派发命令标记 `caseExecution` 并把 `dispatchMode` 传给 `ExecutionDispatcher`。
- `ExecutionDispatcher.resolveRouteForCase(userId, dispatchMode)`：显式 `LOCAL/PLATFORM` 优先；否则按用户个人执行机地址 → `LOCAL`，否则 `PLATFORM`。非用例级入口（调试 / 创建并执行）保留原有 `resolveRoute(userId, projectId)` 项目优先逻辑。
- `assertExecutable` 等批量预检保持原行为。

## 兼容性

- 存量用例无 `execution_config`：后端不注入配置字段，原有执行组装逻辑不变；前端默认配置在点击执行时显式传入。
- 保存执行配置时同步写入旧的 `test_cases.execution_mode` 与 `login_method_id` 字段，保持列表页 / 元信息展示一致。
