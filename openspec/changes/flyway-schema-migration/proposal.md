# Proposal: `flyway-schema-migration`

## 为什么改

数据库表结构同步长期靠「手工去 MySQL 执行 `sql/V*.sql`」，已经连续引发故障：

1. **2026-12-13 两个接口 500**：代码已包含 `environments.default_login_method_id`、`variable_sources` 与 `nlp_optimize_record` 表，但迁移脚本没执行，日志报
   `Unknown column 'default_login_method_id' in 'field list'` 与 `Table 'uitest.nlp_optimize_record' doesn't exist`。
2. **空库初始化本身就是坏的**：`start-platform.bat` 用 `node` 合并 `init.sql + 所有 V*.sql` 后 source，但 `init.sql` 被原地维护过，
   其中已包含后来的列（如 `test_cases.execution_mode`），再叠加 `V20260821__add_test_case_execution_mode.sql` 必然 `Duplicate column name`，
   中途报错即停，产生「半初始化」库。
3. **脚本版本号重复**：`V20260820` 有 3 个文件、`V20260821`/`V20260822`/`V20260824`/`V20261125`/`V20261204`/`V20261205` 各 2 个。
   手工执行时靠文件名排序勉强可用，但任何工具化方案都会拒绝。
4. **容器化部署后没人跑 SQL**：服务跑在 Docker（`stp-platform`），`start-platform.bat` 那套本地初始化逻辑完全用不上，
   新脚本只能靠人记得去 `docker exec mysql` 手工补。

结论：缺少机器可执行的表结构版本管理，靠「记得手工执行」不可靠。

## 改什么

1. **引入 Flyway 8.5.13**（`flyway-core` + `flyway-mysql`，版本由 Spring Boot 2.7.18 管理），服务启动时自动执行 `classpath:sql` 下的迁移脚本。
2. **现有库标记为已执行**：`baseline-on-migrate: true` + `baseline-version: 20261208`，
   首次启动在非空库创建 `flyway_schema_history` 并写入 BASELINE 记录，`<= 20261208` 的脚本一律视为已执行、不重放。
3. **重建结构基线**：`sql/init.sql`（只覆盖 9 张表且已过时）替换为 `sql/V1__init.sql`（`mysqldump --no-data` 导出的 30 张表完整快照），
   让空库可以一次建成，不再依赖「init.sql + 一堆增量脚本」的脆弱链条。
4. **历史脚本归档**：30 个历史增量脚本移到 `resources/sql-archive/`（在 `classpath:sql` 之外），保留追溯价值、不参与执行。
5. **去掉手工执行入口**：`start-platform.bat` 删除 node 合并 + `source` 的全量建表逻辑，改为提示「由 Flyway 启动时自动建表」。
6. **规则固化**：AGENTS.md 新增 3.1.1 节、`.codebuddy/rules` 更新迁移条目、`sql/migration-guide.md` 重写为 Flyway 规范。

## 影响范围

| 区域 | 影响 |
|---|---|
| `backend/platform-service/pom.xml` | 新增 `flyway-core`、`flyway-mysql`、`flyway-maven-plugin`（仅手工调用，不绑定生命周期） |
| `application.yml` | 新增 `spring.flyway` 配置块 |
| `resources/sql/` | `init.sql` → `V1__init.sql`（快照替换）；历史脚本 → `sql-archive/`；`migration-guide.md` 重写 |
| `start-platform.bat`（GBK） | 删除手工建表段，保留 `CREATE DATABASE IF NOT EXISTS` |
| 数据库 | 新增 `flyway_schema_history` 表（每库一张），业务表结构不变 |
| 部署流程 | 服务器不再需要手工执行 SQL；jar/镜像更新后启动即迁移 |

## 不做的事

- 不改任何业务表结构、不动业务数据
- 不引入 Flyway Teams 特性（`clean` 已显式禁用）
- 不回溯改写历史脚本内容（只重命名冲突版本、整体归档）
