# Design: execution-login-override

## 关键决策

### 1. 临时账户走执行接口的一个字段，而不是新建接口或复用"改绑定"

- `ExecuteCaseRequest.loginMethodId`：`null` / 缺省 = 不覆盖，`""` = 本次不登录，其余 = 账户 id
- 理由：账户解析、登录负载组装、YAML 剔除登录 task 等逻辑都在 `CaseExecutionService.buildExecuteRequest` 一条路径上，只在"取哪个账户"这一步插入优先级即可，不复制任何登录逻辑
- 空串有含义，前端封装里用 `?? undefined` 而不是 `|| undefined`，否则"不登录"会被吞掉

### 2. 账户解析优先级：本次临时指定 > 用例直绑 > 环境默认

```java
String loginMethodId = overrideLoginId != null ? overrideLoginId
        : environmentService.resolveCaseLoginMethodId(testCase.getLoginMethodId(), testCase.getEnvironmentId());
```

- 临时账户先校验存在性与项目归属（`IllegalArgumentException` → 400），防止借执行接口用到别的项目的账号
- 账户存在但被禁用时沿用既有语义：跳过统一登录，由用例自身描述完成登录

### 3. 弹窗里的选择如何落地：纯函数 `loginDecision`

| 用户选择 | 生效账户 | 记住 | override（本次执行） | persist（写回绑定） |
|---|---|---|---|---|
| 未改 | 任意 | 否 | `null` | `null` |
| 改了 | 任意 | 否 | 所选 | `null` |
| 改了 | 任意 | 是 | 所选（与生效相同则 `null`） | 所选（与直绑相同则 `null`） |
| 不登录 | 环境有默认 | 是 | `""` | `null` + 警告 |
| 不登录 | 环境无默认 | 是 | `""` | `""`（解绑） |

- 生效账户 = 用例直绑 > 环境默认。"记住不登录"在环境有默认账户时做不到（解绑后会回落），如实提示并指向项目设置，不做隐式清空环境默认账户
- 写回用例绑定与执行是两步：先 `PUT /cases/{id}`，成功后再发起执行；写回失败则不执行并提示

### 4. 候选账户按环境登录类型筛选：纯函数 `candidateAccounts`

- 环境默认账户是 CAS / 本地 → 只列同类型账户；环境没有默认账户（或默认账户已不在列表）→ 列出全部
- "不登录"是下拉里单独的一项，免登录类型的账户不算候选
- 当前生效的账户即使不符合筛选也追加进候选，否则下拉显示不出选中项
- 用例直绑了与环境默认不同类型的账户时，这个账户会出现在候选末尾

### 5. "不登录"的入口保护

- 不登录就没有登录网址做入口，目标网址必须来自用例测试地址或 YAML 的 `web.url`（与后端 `resolveTargetUrl` 顺序一致）
- 详情页把"两者都没有"表示为一个空串传给弹窗，弹窗在"选了不登录 + 入口为空"时拦截并保持打开

## 实现落点

- 后端：`ExecuteController.executeCase` 透传 → `ExecutionOptions.of(environmentId, params, loginMethodId)` → `buildExecuteRequest`
- 前端：`loginDecision` / `candidateAccounts`（`utils/loginAccount.ts`，有单测）→ `views/detail/index.vue` 的 `doExecute` → `caseStore.runCase(..., execPayload)`
- 下拉里"不登录"用哨兵值 `NO_LOGIN_ACCOUNT`：空字符串会被 el-select 当成未选择而显示占位文字

## 已知边界

- 临时账户不会写进执行记录，报告与执行记录里看不出"本次用了临时账户"
- 禁用状态的账户仍在候选里，选中后按既有语义跳过统一登录
