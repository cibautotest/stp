# 验证用例清单

## 自动化单测

- `CaseExecutionConfigExecutionTest.planExecutionConfigOverridesCaseConfig`：计划配置覆盖用例配置（模式/无头/定位/登录/执行方式）
- `CaseExecutionConfigExecutionTest.planWithoutConfigUsesCaseConfig`：计划无配置沿用用例配置
- `PlanExecutionConfigTest`：计划配置执行环境覆盖用例环境 / 未配置沿用用例环境
- `CaseExecutionConfigTest.environmentIdInConfig`：配置中执行环境解析
- 位置：`backend/platform-service/src/test/java/com/smarttesting/platform/service/CaseExecutionConfigExecutionTest.java`、`PlanExecutionConfigTest.java`、`model/CaseExecutionConfigTest.java`

## 手动验收步骤（待用户执行）

1. 编辑测试计划，打开“执行配置”，配置执行方式/执行模式/登录账户/有头无头/定位精度/参数并保存；计划列表出现“已配置执行配置”标记。
2. 执行计划，确认计划内用例按计划配置执行，覆盖用例自身执行配置。
3. 点击“清除配置”并确认，再次执行计划，确认按各用例自身执行配置执行。
4. 计划配置 `dispatchMode=LOCAL/PLATFORM` 时，执行前校验按对应执行方式检查执行环境。
5. 定时任务目标为测试计划时，计划执行配置同样生效。
