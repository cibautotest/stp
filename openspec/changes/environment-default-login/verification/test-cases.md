# Test Cases: environment-default-login

## 单元测试（JUnit 5 + Mockito，Mapper 全 Mock，不连库）

后端全量：`mvn -q -pl platform-service -am test` → 205 个用例，0 失败。

| # | 用例 | 覆盖点 | 代码位置 |
|---|---|---|---|
| U1 | 创建环境：默认账户属于本项目 → 去空格后保存 | 保存校验 | `service/EnvironmentDefaultLoginTest.java` `Create.valid` |
| U2 | 创建环境：默认账户属于其他项目 → 抛异常，不落库 | 保存校验 | `Create.otherProject` |
| U3 | 创建环境：默认账户不存在 → 抛异常 | 保存校验 | `Create.notFound` |
| U4 | 创建环境：未指定 → 存 null 且不查询账户 | 空值处理 | `Create.blank` |
| U5 | 更新：未携带字段 → 保持原值 | 更新语义 | `Update.nullKeeps` |
| U6 | 更新：传空串 → 清除，且显式 `set null` 落库 | 更新语义 / MP 忽略 null 字段 | `Update.emptyClears` |
| U7 | 更新：传其他项目账户 → 抛异常，不更新 | 更新校验 | `Update.invalid` |
| U8 | 解析：用例直绑账户 → 直接返回，不查环境 | 解析顺序 | `Resolve.caseBoundFirst` |
| U9 | 解析：未直绑、环境有默认 → 返回环境默认 | 解析顺序 | `Resolve.envDefault` |
| U10 | 解析：环境无默认 → null | 解析顺序 | `Resolve.envWithoutDefault` |
| U11 | 解析：未选环境 / 环境已删除 → null | 容错 | `Resolve.noEnvOrMissingEnv` |
| U12 | 清空环境上的默认账户引用 | 引用清理 | `clearDefaultLogin` |
| U13 | 执行：未直绑 → 注入环境默认账户 | 执行链路 | `service/CaseExecutionDefaultLoginTest.java` `fallsBackToEnvironmentDefault` |
| U14 | 执行：直绑账户优先于环境默认 | 执行链路 | `caseBindingWins` |
| U15 | 执行：无默认账户 → 不注入登录负载 | 执行链路 | `noDefaultNoLogin` |

## API 实测（本机运行中的平台，经网关 8080）

| # | 步骤 | 输入 | 预期 |
|---|---|---|---|
| A1 | 创建环境 | `defaultLoginMethodId` 指向其他项目的账户 | 400，`登录账户不存在或不属于该项目` |
| A2 | 创建环境 | `defaultLoginMethodId` = 不存在的 id | 400 |
| A3 | 创建环境 | 合法账户 | 201，回显 `defaultLoginMethodId` |
| A4 | 更新环境 | `defaultLoginMethodId` = `""` | 200，字段为 null，**库中已清除** |
| A5 | 更新环境 | 请求体不含该字段 | 200，字段保持清除后的 null |
| A6 | 更新环境 | 合法账户 | 200，字段回显 |
| A7 | 最终脚本预览 | 给用例所选环境设默认账户后 `GET /cases/{id}/final-script` | `loginMethod.id` = 环境默认账户 |
| A8 | 删除登录账户 | `DELETE /login-methods/{id}` | 204，所有环境的 `defaultLoginMethodId` 不再指向它 |
| A9 | 最终脚本预览 | A8 之后 | `loginMethod` 为 null |
