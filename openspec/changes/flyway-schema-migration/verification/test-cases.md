# 验收用例：`flyway-schema-migration`

环境：Windows + Docker Desktop（容器 `zealous_mcnulty` = mysql:latest，库 `uitest`，root/cib@1234），
JDK 11（`C:\Program Files\Java\jdk-11.0.32`）。

| ID | 用例 | 步骤 | 预期结果 | 结论 |
|---|---|---|---|---|
| FW-01 | 后端编译 | `mvn -q -pl platform-service -am compile -DskipTests` | exit 0，无编译错误 | 通过 |
| FW-02 | 空库全量建库 | 建临时库 `uitest_flyway_probe`，用 `SPRING_DATASOURCE_URL` 指向它启动服务（`--server.port=18081`） | 日志 `Migrating schema ... to version "1 - init"` + `Successfully applied 1 migration` + `Started PlatformApplication`；库中 31 张表（30 业务 + history） | 通过 |
| FW-03 | 空库结构完整性 | 查 `information_schema` 核对关键列 | `environments` 含 `default_login_method_id`、`variable_sources`；`nlp_optimize_record` 存在；`QRTZ_*` 11 张表存在 | 通过 |
| FW-04 | 存量库 baseline 接管 | `SPRING_DATASOURCE_URL` 指向现有 `uitest` 启动（`--server.port=18082`） | 日志 `Creating Schema History table ... with baseline` + `Successfully baselined schema with version: 20261208` + `No migration necessary` + 启动成功 | 通过 |
| FW-05 | baseline 记录正确 | 查 `uitest.flyway_schema_history` | 仅 1 条：`installed_rank=1, version=20261208, type=BASELINE, success=1`，description 中文完整（hex 前缀 `E58E86E58FB2` = 「历史」） | 通过 |
| FW-06 | 增量脚本自动执行 | 临时新增 `V20261213__flyway_selftest.sql`（建 `_flyway_selftest` 表），启动指向 `uitest`（`--server.port=18083`） | 日志 `Migrating schema uitest to version "20261213 - flyway selftest"` + `Successfully applied 1 migration`，表被创建 | 通过 |
| FW-07 | 自检清理后可正常启动 | 删除自检脚本、drop 测试表、delete 对应 history 记录后重启（`--server.port=18084`） | `Successfully validated 2 migrations` + `Schema uitest is up to date` + 启动成功，无 `missing migration` 报错 | 通过 |
| FW-08 | 同版本号拒绝（历史问题复现） | 保留旧的重复版本号脚本运行时启动服务 | 报 `Found more than one migration with version 20260820`（修复前现象，已通过加小数序号归档解决） | 已复现并修复 |
| FW-09 | 归档目录不被扫描（历史问题复现） | 把历史脚本放在 `sql/archive/` 时启动空库 | 报 `Table 'case_directories' already exists`（证明 classpath 递归扫描，已改为 `sql-archive/`） | 已复现并修复 |
| FW-10 | 快照会话变量兼容性（历史问题复现） | mysqldump 原样作为 V1 执行 | 报 `Cannot modify @@session.sql_log_bin inside a transaction`（已删除 4 行相关语句） | 已复现并修复 |
| FW-11 | 启动脚本不再手工建表 | 检查 `start-platform.bat` | 无 `node -e "..."` 合并语句、无 `source %MERGED_SQL%`；保留 `CREATE DATABASE IF NOT EXISTS`；文件仍为 GBK 编码 | 通过 |
| FW-12 | 规则已固化 | 检查 `AGENTS.md` 与 `.codebuddy/rules/项目架构与开发规范.mdc` | 均包含「只能新增 V 脚本 / 禁止手工 DDL / 版本号 > 20261208 / 已执行脚本禁止修改」 | 通过 |
| FW-13 | 部署后接口回归（用户执行） | 前端刷新 `/api/platform/nlp/stats?days=30` 与 `/api/platform/environments?projectId=...` | 返回 200 正常数据 | 待用户确认 |

## 未覆盖项

- 服务器 `10.3.71.x` 首次启动的 baseline 行为（同一代码路径，建议部署后看启动日志确认一次）
- 多实例并发启动时的 Flyway 锁竞争（`isClustered=false` 单实例场景，暂不验证）
