<arg_value># 验证证据：case-parameterization-environments

> 实施过程中回填。每项记录：命令、退出码、关键输出摘要、日期。
> 端到端项（E01–E17）由项目负责人执行后，把执行记录 ID / 引擎日志摘录 / 截图路径回填到对应行。

## 1. 编译与单测（开发代理回填）

> 环境：Windows + PowerShell；JDK 11 位于 `C:\Program Files\Java\jdk-11.0.32`（本机无 `D:\jdk-11`，命令前 `$env:JAVA_HOME` 指向该路径）。日期：2026-11-29。

| 编号 | 命令 | 退出码 | 摘要 | 日期 |
|---|---|---|---|---|
| C01 | `cd backend; mvn -q -pl platform-service -am compile -DskipTests` | 0 | 无输出（`-q`） | 2026-11-29 |
| C02 | `cd backend; mvn -q -pl platform-service -am test` | 0 | surefire 汇总：19 个测试类、118 个用例，failures=0、errors=0、skipped=0 | 2026-11-29 |
| C03 | `cd execute-service; npx tsc --noEmit` | 0 | `error TS` 计数 = 0 | 2026-11-29 |
| C04 | `cd execute-service; npx vitest run` | 0 | 74 passed / 0 failed；其中本变更新增 5 个文件 46 个用例：`placeholder.test.ts`(22)、`code-recorder-restore.test.ts`(8)、`worker-placeholder.test.ts`(4)，以及原有 `yaml-runner`(6)、`dump-collector`(9)、`status-error-status`(3)；另 22 为 `dist/tests/` 下构建产物副本被重复收集（存量现象，非新增） | 2026-11-29 |
| C05 | `cd execute-service; npm run build` | 0 | `tsc` 构建成功，`dist/index.js` 生成时间 23:25 | 2026-11-29 |
| C06 | `read_lints`（全部新增与改动的前端文件） | — | 错误数 0（共检查 22 个文件）。`vue-tsc --noEmit`：全仓 58 条错误全部为存量（`AxiosResponse` 类型与拦截器解包不一致、`useYamlEditor` 隐式 any 等），新增/改动文件中新增错误 0 条；`views/detail/index.vue` 由存量报错降为 0 | 2026-11-29 |
| C07 | `cd frontend; npx vitest run` | 0 | 3 个测试文件 26 个用例全部通过：`utils/placeholder.test.ts`(8)、`utils/script-diagnostics.test.ts`(9)、`utils/index.test.ts`(9) | 2026-11-29 |
| C08 | `cd frontend; npm run build` | 0 | `✓ built in 44.01s`（>500kB chunk 警告为存量） | 2026-11-29 |

单测与规格对应关系见 `test-cases.md` 第一节。

### 1.1 调整后复验（2026-11-30，执行环境改为用例级字段，`tasks.md` 第 14 组）

| 编号 | 命令 | 退出码 | 摘要 | 日期 |
|---|---|---|---|---|
| C02' | `cd backend; mvn -q -pl platform-service -am test` | 0 | surefire 汇总：19 个测试类、**121** 个用例（较首版 +3），failures=0、errors=0；日志中的 `ERROR` 行来自存量 `ExecutionStatusSyncServiceTest` 的预期分支，非失败 | 2026-11-30 |
| C06' | `read_lints`（本轮改动的前端文件）+ `npx vue-tsc --noEmit` | — | `read_lints` 错误数 0；`vue-tsc` 全仓 58 条错误与首版基线一致（均为存量），本轮新增 0 条（期间引入的 1 条 `environmentId` 类型缺失已修复） | 2026-11-30 |
| C08' | `cd frontend; npm run build` | 0 | `✓ built in 20.88s` | 2026-11-30 |
| C07' | `cd frontend; npx vitest run`（占位符卡片关闭修复后） | 0 | 4 个测试文件 **33** 个用例全部通过：新增 `composables/useAnchoredPopover.test.ts`(7)，其余 26 例不变；red 阶段（模块未实现）退出码 1 | 2026-11-30 |
| C06'' | `read_lints` + `npx vue-tsc --noEmit`（卡片关闭修复后） | — | `read_lints` 4 个改动文件 0 错误；`vue-tsc` 全仓 58 条（与基线一致，期间引入的 3 条动态 `:ref` 类型错误已消除） | 2026-11-30 |
| C08'' | `cd frontend; npm run build`（卡片关闭修复后） | 0 | `✓ built in 20.24s` | 2026-11-30 |
| — | 浏览器实测（点卡片外关闭） | — | **未做**：本地环境无 DOM 测试基建（未引入 jsdom / test-utils，避免新增依赖），页面需账号 + 验证码登录，开发代理未持有账号；行为由项目负责人在页面上确认 | 2026-11-30 |

### 1.2 占位符联想补全（2026-11-30，`tasks.md` 第 16 组）

| 编号 | 命令 | 退出码 | 摘要 | 日期 |
|---|---|---|---|---|
| C07'' | `cd frontend; npx vitest run`（联想补全） | 0 | 4 个测试文件 **42** 个用例全部通过：`utils/placeholder.test.ts` 由 8 例增至 **17 例**（新增联想补全 9 例），其余 25 例不变；red 阶段（纯函数未实现）退出码 1 | 2026-11-30 |
| C06''' | `read_lints` + `npx vue-tsc --noEmit`（联想补全） | — | 14 个新增 / 改动文件 `read_lints` 0 错误；`vue-tsc` 全仓 58 条（与基线一致，新增 0） | 2026-11-30 |
| C08''' | `cd frontend; npm run build` | 0 | `✓ built in 20.44s` | 2026-11-30 |
| — | 浏览器实测（候选弹出 / 过滤 / 补全 / 输入框回填） | — | **未做**（同上：无 DOM 测试基建、页面需登录）；对应验收用例 E20，由项目负责人确认 | 2026-11-30 |
| C07''' | `cd frontend; npx vitest run`（测试地址校验修复 + 补全共存后） | 0 | 4 个测试文件 **45** 个用例全部通过：`utils/placeholder.test.ts` 20 例（新增"测试地址格式校验" 3 例），其余 25 例不变；red 阶段（`isTestUrlAcceptable` 未实现）退出码 1 | 2026-11-30 |
| C08'''' | `cd frontend; npm run build`（测试地址校验修复后） | 0 | `✓ built in 24.92s`；`vue-tsc` 全仓 58 条（与基线一致），改动文件 `read_lints` 0 错误 | 2026-11-30 |
| — | 浏览器实测（测试地址填 `${baseUrl}` 后执行） | — | **未做**：由项目负责人在页面上确认（E04 / E06） | 2026-11-30 |
| — | 执行引擎 | — | 本轮未改动执行引擎代码，沿用 C03–C05 结果 | — |

### 1.3 录制脚本保留参数化 / 确认框独立按钮 / 替换预览（2026-11-30，`tasks.md` 第 18 组）

| 编号 | 命令 / 检查 | 退出码 | 结果 | 日期 |
|---|---|---|---|---|
| C04'' | `cd execute-service; npx vitest run test/code-recorder-restore.test.ts test/worker-placeholder.test.ts`（red，还原逻辑未实现前） | 1 | 18 例中 **5 例失败**（YAML semantic 还原、`@ai` 语义还原、拼接子串还原、`targetUrl` 还原、Worker 透传 `rawTargetUrl`），其余 13 例通过 | 2026-11-30 |
| C04''' | 同上（green，实现后） | 0 | 2 个测试文件 **18** 例全部通过：`code-recorder-restore.test.ts` 13 例（新增 5 例）、`worker-placeholder.test.ts` 5 例（新增 2 例） | 2026-11-30 |
| C03' | `cd execute-service; npx tsc` | 0 | 无输出 | 2026-11-30 |
| C05' | `cd execute-service; npx vitest run` | 0 | 7 个测试文件 **81** 例全部通过 | 2026-11-30 |
| C05'b | `cd execute-service; npm run build` | 0 | `tsc` 无输出；`dist/recorder/code-recorder.js` 构建时间 2026-12-01 00:01:48。**运行中的引擎（`node dist/index.js`）需重启后生效** | 2026-11-30 |
| C07'''' | `cd frontend; npx vitest run`（替换预览） | 0 | 4 个测试文件 **50** 例全部通过：`utils/placeholder.test.ts` 25 例（新增"resolvePreview" 5 例），其余 25 例不变；red 阶段（函数未实现）模块导入失败 | 2026-11-30 |
| C06'''' | `read_lints` + `npx vue-tsc --noEmit` | — | 7 个新增 / 改动文件 `read_lints` 0 错误；`vue-tsc` 全仓 58 条（与基线一致，期间引入的 2 条 `PlaceholderSource` 类型错误已消除） | 2026-11-30 |
| C08''''' | `cd frontend; npm run build` | 0 | `✓ built in 22.59s` | 2026-11-30 |
| C06''''' | `read_lints` + `npx vue-tsc --noEmit`（预览改为按钮 + 浮窗后） | — | 3 个改动文件 `read_lints` 0 错误；`vue-tsc` 全仓 58 条（与基线一致） | 2026-12-01 |
| C08'''''' | `cd frontend; npm run build`（预览改为按钮 + 浮窗后） | 0 | `✓ built in 32.25s`；Vitest 50 例不变 | 2026-12-01 |
| C01' | `cd backend; mvn -q -pl platform-service -am test -Dtest=CaseParamValidationTest`（全空参数行修复后；本机 JDK 11 位于 `C:\Program Files\Java\jdk-11.0.32`） | 0 | surefire：`Tests run: 8, Failures: 0, Errors: 0`（新增"全空参数行被忽略"1 例，"非法名称"用例改为"名称为空但填了默认值仍拒绝"） | 2026-12-01 |
| C07''''' | `cd frontend; npx vitest run`（全空参数行修复后） | 0 | 4 个测试文件 **52** 例通过（新增 2 例） | 2026-12-01 |
| C08''''''' | `cd frontend; npm run build`（全空参数行修复后） | 0 | `✓ built in 24.58s`；`vue-tsc` 58 条（与基线一致） | 2026-12-01 |
| — | API 实测（用户反馈的 `PUT /api/platform/cases/{id}` 请求体重放） | — | **未做**：需登录态；且运行中的 platform-service 未重启（开发代理未持有数据库密码），重启后由负责人重放确认 | 2026-12-01 |

### 1.4 环境配置页分页签 + 变量描述（2026-12-01，`tasks.md` 第 19 组）

| 编号 | 命令 / 检查 | 退出码 | 结果 | 日期 |
|---|---|---|---|---|
| C01'' | `cd backend; mvn -q -pl platform-service -am test -Dtest=EnvironmentServiceTest,EnvironmentApiTest,ParameterServiceTest`（red：`setVariableDesc` 未定义，编译失败退出码 1 → 实现后） | 0 | surefire：`EnvironmentServiceTest` **15** 例（新增"变量描述" 2 例）、`EnvironmentApiTest` 12 例、`ReportEnvironmentTest` 2 例，全部通过 | 2026-12-01 |
| C02' | `cd backend; mvn -q -pl platform-service -am compile -DskipTests` | 0 | 无输出 | 2026-12-01 |
| — | 迁移文件 | — | `V20261201__add_environment_variable_desc.sql` 首 3 字节 `2D 2D 20`，**无 BOM**；**本地库未执行**（无数据库密码） | 2026-12-01 |
| C07'''''' | `cd frontend; npx vitest run` | 0 | 4 个测试文件 **55** 例通过（新增"环境变量行 ↔ variables / variableDesc" 3 例） | 2026-12-01 |
| C06'''''' | `read_lints` + `npx vue-tsc --noEmit` | — | 3 个改动文件 `read_lints` 0 错误；`vue-tsc` 全仓 58 条（与基线一致，环境组件 / placeholder.ts / types 相关 0 条） | 2026-12-01 |
| C08'''''''' | `cd frontend; npm run build` | 0 | `✓ built in 19.97s` | 2026-12-01 |
| — | 页面实测（E28）与 API 实测（环境带 `variableDesc`） | — | **未做**：本地库未执行迁移 `V20261201`、platform-service 未重启、页面需登录，由负责人确认 | 2026-12-01 |
| — | 引擎实测（含 `${paramKey}` 的用例 NLP 执行 → 看录制脚本） | — | **未做**：需大模型与登录态，由项目负责人重启引擎后确认（E10 / E24） | 2026-11-30 |
| — | 浏览器实测（执行不弹框 / 确认执行按钮 / 替换预览高亮与悬浮） | — | **未做**：页面需登录，由项目负责人确认（E25 / E26 / E27） | 2026-11-30 |

## 2. 数据库迁移（开发代理回填）

| 项 | 证据 |
|---|---|
| 迁移文件（首版） | `backend/platform-service/src/main/resources/sql/V20261129__add_case_params_and_environments.sql` |
| BOM 检查 | 2026-11-29 复查：文件首 3 字节 `2D 2D 20`（`-- `），**无 BOM** |
| 迁移文件（第 14 组） | `backend/platform-service/src/main/resources/sql/V20261130__add_case_environment_id.sql`（`test_cases` 加 `environment_id VARCHAR(64) DEFAULT NULL`）；已写入，去 BOM 临时文件首 3 字节 `2D 2D 20`，**无 BOM** |
| **本地 `uitest` 库应用 `V20261130`** | **未执行**（2026-11-30）：用 `application.yml` 里的数据源默认账号连接被拒（本机库使用负责人自定义密码），开发代理未持有凭据。需负责人执行：`mysql -u<用户> -p uitest < V20261130__add_case_environment_id.sql`（文件须无 BOM）。**执行前不要重启新版 platform-service** |
| `SHOW CREATE TABLE environments` / `case_caches` / 新列 | 本轮未重新导出：本机 `mysql.exe` 连接需数据库密码（环境变量 `MYSQL_PASSWORD` 未设置），开发代理未持有凭据。**服务器部署前由项目负责人执行迁移并按本表逐项确认** |

## 3. 端到端（项目负责人回填）

| 编号 | 执行记录 ID / 日志摘录 / 截图 | 结论 | 日期 |
|---|---|---|---|
| E01 | 待填 | 待填 | 待填 |
| E02 | 待填 | 待填 | 待填 |
| E03 | 待填 | 待填 | 待填 |
| E04 | 待填 | 待填 | 待填 |
| E05 | 待填 | 待填 | 待填 |
| E06 | 待填 | 待填 | 待填 |
| E07 | 待填 | 待填 | 待填 |
| E08 | 待填（引擎日志缓存命中摘录） | 待填 | 待填 |
| E09 | 待填 | 待填 | 待填 |
| E10 | 待填（脚本片段） | 待填 | 待填 |
| E11 | 待填 | 待填 | 待填 |
| E12 | 待填 | 待填 | 待填 |
| E13 | 待填（引擎 warn 摘录） | 待填 | 待填 |
| E14 | 待填 | 待填 | 待填 |
| E15 | 待填 | 待填 | 待填 |
| E16 | 待填 | 待填 | 待填 |
| E17 | 待填 | 待填 | 待填 |
