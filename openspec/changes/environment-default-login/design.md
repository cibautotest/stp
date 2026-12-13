# Design: environment-default-login

## D1 账户模型：环境只存"默认账户"引用，账户仍是项目级资产

**选项**
- A. `login_methods` 增加 `environment_id`，账户归属环境
- B. `environments.default_login_method_id` 指向既有账户（**采用**）

**理由**：B 不改 `login_methods` 表、不动引擎登录流程与缓存 id（`login_{methodId}`），存量数据零迁移；"一个环境多个账户"通过"项目级账户池 + 环境选默认 + 用例可覆盖"表达，满足需求且改动最小。A 会让同一账号在多个环境重复录入。

## D2 解析顺序：用例直绑 > 环境默认 > 无

`EnvironmentService.resolveCaseLoginMethodId(caseLoginMethodId, caseEnvironmentId)` 为纯解析入口：
- 用例 `login_method_id` 非空 → 直接返回（存量行为不变）
- 否则取用例 `environment_id` 对应环境的 `default_login_method_id`
- 环境不存在/已删除 → null（不阻断执行，与"环境解析失败按无环境处理"的既有口径一致）

接入点：`CaseExecutionService`（执行已有用例）与 `CreateAndExecuteService`（创建即执行，请求未指定账户时回退到请求指定环境的默认账户）。调试执行（`/execute/debug`）由前端显式传入账户，不走回退。

## D3 校验与引用清理

- 保存环境：`defaultLoginMethodId` 非空时必须存在且 `project_id` 相同，否则 `IllegalArgumentException`（→ 400）
- 更新语义：`null` = 不改；空串 = 清除；非空 = 校验后覆盖
- 删除登录账户：除既有"被用例引用禁止删除"外，先清空 `environments.default_login_method_id` 的引用（`UpdateWrapper set null`）

## D4 幂等与部署

- 迁移 SQL 仅 `ALTER TABLE environments ADD COLUMN ...`；重复执行的 1060 由 `init-db.js --force` 安全跳过
- `init-db.js` 的 `REQUIRED` 清单补齐 `environments`、`scheduled_tasks`、`case_caches` 与 QRTZ 表，避免旧库被误判"已完整"
