# 验证用例清单：case-execution-config

## 后端（JUnit 5 + Mockito）

| 编号 | 用例 | 代码位置 | 覆盖点 |
|---|---|---|---|
| B1 | `CaseExecutionConfigTest`（4 条） | `backend/platform-service/src/test/java/com/smarttesting/platform/model/CaseExecutionConfigTest.java` | 无配置默认值（不登录/NLP/有头/深度定位/执行方式）；用户地址 → LOCAL 否则 PLATFORM；非法 JSON 回退；已保存配置合并与字段校验 |
| B2 | `ExecutionDispatcherTest` 新增 3 条 | `backend/platform-service/src/test/java/com/smarttesting/platform/service/ExecutionDispatcherTest.java` | 用例级 `dispatchMode` 优先；未配置按用户个人地址默认规则；用例级派发走 LOCAL 不读取项目设置 |
| B3 | `CaseExecutionConfigExecutionTest`（3 条） | `backend/platform-service/src/test/java/com/smarttesting/platform/service/CaseExecutionConfigExecutionTest.java` | 保存的执行配置在未显式传参时生效；显式传参优先；`mergeExecutionConfig` 空值与互补规则 |

## 前端（Vitest）

| 编号 | 用例 | 代码位置 | 覆盖点 |
|---|---|---|---|
| F1 | `caseExecutionConfig.test.ts`（4 条） | `frontend/src/utils/caseExecutionConfig.test.ts` | 默认配置与执行方式默认规则；空/非法 JSON 回退；已保存配置解析与非法字段过滤；序列化 round-trip |
| F2 | 原有 `executionOptions.test.ts` 回归 | `frontend/src/utils/executionOptions.test.ts` | 执行方式可用性与调优项逻辑不回归 |

## 静态检查

- 后端：`mvn -q -pl platform-service -am test -DfailIfNoTests=false`
- 前端：`npm test`、`npm run type-check`
- 诊断：改动前端文件 `ReadLints` 无诊断

## 不在本次范围

- 端到端浏览器执行验证（用户明确本次只需基础单元测试）
