# Report: environment-default-login

## 结论：通过（后端范围）

规格 `specs/environment-login/spec.md` 的 5 个场景全部有单测与 API 实测覆盖，结果与预期一致。

## 验证范围

| 层 | 方式 | 结果 |
|---|---|---|
| 服务层校验 / 更新语义 / 解析顺序 / 引用清理 | 单测 12 例 | 通过 |
| 执行链路回退（用例直绑 > 环境默认 > 无） | 单测 3 例 | 通过 |
| HTTP 接口行为（真实库） | API 实测 10 步 | 通过 |
| 后端全量回归 | 205 例 | 0 失败 |

## 实测发现并修复的问题

**清除默认账户未落库**：MyBatis-Plus `updateById` 默认忽略 null 字段，"传空串清除"在 mock mapper 的单测中通过，但真实库里字段保持原值。由 API 实测 A4/A5 发现，已改为显式 `UpdateWrapper.set(null)` 并补了单测断言（U6）。

## 未验证项

- 真实执行引擎端到端：本次只验证到平台组装的 `ExecuteRequest.loginMethod`（经最终脚本预览接口），未触发一次真实的"环境默认账户 → 引擎登录阶段"执行。待前端账户切换入口完成后在 `case-detail-run-log` 的端到端验收中覆盖。
- `CreateAndExecuteService`（创建即执行）的回退分支只有编译与既有回归覆盖，没有新增单测与 API 实测。

## 部署清单

- `backend/**` → platform-service jar 需重新打包部署
- `backend/.../sql/V20261205__environment_default_login_method.sql` → 服务器 MySQL 手工执行（先去 BOM）
- `docker/init-db.js` → 本地开发脚本，无需部署

## 前端承接（本变更未含界面）

- tasks.md 第 11、12 项保持未勾选，由 `create-page-simplify`（环境配置弹窗"基本信息"的登录类型/默认账户、创建页账户切换）与 `case-detail-run-log`（详情页账户切换）承接。
- 因此本变更暂不归档。
