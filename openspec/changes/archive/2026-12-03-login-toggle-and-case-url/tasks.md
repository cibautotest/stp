# 任务清单：login-toggle-and-case-url

> 进度追踪唯一事实源：实施过程中实时勾选 [x]

## 1. 数据模型与校验

- [x] 1.1 新增迁移 `V20261125__add_login_method_enabled.sql`（`login_methods.enabled`，默认 1），无 BOM，已在本地 uitest 库执行成功（`SHOW COLUMNS` 返回 `enabled tinyint(1) NO 1`）
- [x] 1.2 `LoginMethod` 实体新增 `enabled` 字段；`mvn -q -pl platform-service -am compile -DskipTests` 退出码 0
- [x] 1.3 `projectId` 必填校验从实体移到 `LoginMethodService.createMethod`；`updateMethod` 缺省时沿用原值，修复更新登录方式 400

## 2. 执行下发

- [x] 2.1 `CaseExecutionService`：登录注入按 `enabled` 判断（禁用则不注入、不剥离登录 task）；新增静态 `resolveTargetUrl(caseUrl, yamlScript)`，三种模式统一用例地址优先、回退 YAML 提取
- [x] 2.2 `CreateAndExecuteService`：创建用例时把 `targetUrl` 落入 `test_cases.url`；登录注入按 `enabled` 判断
- [x] 2.3 `execute-service` 的 `yaml-runner` YAML 模式：导航地址改为 `targetUrl` 优先、回退脚本 `web.url`，保持“与登录地址相同则跳过重复导航”；`npx tsc --noEmit` 退出码 0

## 3. 前端

- [x] 3.1 详情页新增“测试地址”输入框（登录已启用且缓存就绪时自动填登录地址并锁定，否则可编辑）；保存与执行前必填校验，保存写入 `test_cases.url`
- [x] 3.2 登录方式管理弹窗新增“统一登录”开关，保存载荷补 `enabled` 与 `projectId`
- [x] 3.3 `CaseMetaBar` 的登录方式标签体现禁用态（虚线灰底 + 文案“（已禁用）”）

## 4. 测试与验证

- [x] 4.1 后端单测：`CaseExecutionUrlTest`（5 项）、`LoginMethodServiceUpdateTest`（3 项）、`LoginMethodValidationTest`（2 项）；既有 `CaseExecutionServiceTest` 补 2 项并修正 1 项行为断言；既有 `LoginMethodServiceTest`（5 项）保持原样未改动；全量 46 项通过
- [x] 4.2 三层编译验证：`mvn test` 退出码 0、引擎 `npx tsc` 退出码 0、前端 `vue-tsc` 改动文件 0 错误、`npm run build` 退出码 0
- [ ] 4.3 API 实测：更新登录方式不带 `projectId` 返回 200、用例 `url` 可读回 —— **受阻**：本地 platform-service 运行在 Docker 容器内，本地代码改动需重新构建镜像/部署后才生效，本次未重启容器，改由 Bean Validation 与 Service 单测覆盖根因
- [x] 4.4 验证证据与结论写入 `verification/`
