# Tasks: environment-default-login

## 后端

- [x] 1. 迁移 SQL `V20261205__environment_default_login_method.sql`（仅新增列）
- [x] 2. `Environment` 实体新增 `defaultLoginMethodId`
- [x] 3. `EnvironmentService`：保存校验（同项目）、更新语义（null 不改 / 空串清除）、`resolveCaseLoginMethodId`、`clearDefaultLogin`
- [x] 4. `CaseExecutionService` / `CreateAndExecuteService` 接入解析顺序
- [x] 5. `LoginMethodService.deleteMethod` 清空环境引用
- [x] 6. `docker/init-db.js` 校验清单补齐新表与新列

## 测试

- [x] 7. 单测（red→green）：`EnvironmentDefaultLoginTest`（校验、更新语义、解析顺序、引用清理）
- [x] 8. 单测：`CaseExecutionDefaultLoginTest`（执行链路回退到环境默认账户）
- [x] 9. 编译 `mvn -q -pl platform-service -am compile -DskipTests` 通过
- [x] 10. API 实测：环境 CRUD 带 `defaultLoginMethodId`、跨项目拒绝、非法账户 400

## 前端（后续变更承接）

- [x] 11. 环境配置弹窗"基本信息"增加登录类型与默认账户选择（由 `case-detail-run-log` 完成：登录类型取默认账户的类型，不新增环境字段；验证见其 verification/evidence.md 第 7 节）
- [x] 12. 创建页 / 详情页"登录账户"切换（创建页由 `create-page-simplify` 完成；详情页 / 列表页按"直绑 > 环境默认"显示生效账户，由 `case-detail-run-log` 完成）
- [x] 13. 同一环境下临时换账户：执行接口支持本次临时账户，详情页"确认执行"可选账户并"后续都用这个账户"（由 `execution-login-override` 完成；列表页确认执行未接入）
