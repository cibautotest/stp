# Spec Delta: `db-migration`

## ADDED Requirements

### Requirement: 表结构变更必须通过 Flyway 迁移脚本交付

系统 SHALL 通过 Flyway 在 platform-service 启动时自动执行 `classpath:sql` 下未应用的迁移脚本；
任何建表 / 加列 / 改列 / 建索引 MUST 以新增 `V<yyyyMMdd>__<desc>.sql` 的形式交付，
MUST NOT 通过手工连库执行 DDL 或修改已执行脚本完成。

#### Scenario: 新增字段随服务启动自动生效

- **GIVEN** 开发者在 `resources/sql/` 新增 `V20261215__add_case_tag.sql`
- **AND** 该脚本版本号大于当前库 `flyway_schema_history` 中的最大版本
- **WHEN** platform-service 启动
- **THEN** Flyway 在 DataSource 就绪后执行该脚本
- **AND** 日志输出 `Migrating schema ... to version "20261215 - add case tag"` 与 `Successfully applied 1 migration`
- **AND** 迁移成功后应用才开始对外提供服务

#### Scenario: 修改已执行脚本被拒绝

- **GIVEN** 某脚本已在 `flyway_schema_history` 中记录为成功
- **WHEN** 有人修改该脚本内容后启动服务
- **THEN** `validate-on-migrate` 校验失败并中止启动，错误包含 `Migration checksum mismatch`
- **AND** 正确做法是新增一个修正脚本而非改旧脚本

### Requirement: 存量库以 baseline 方式接管，不重放历史脚本

系统 SHALL 对「非空且无 `flyway_schema_history`」的库使用 `baseline-version: 20261208` 建立基线，
`<= 20261208` 的迁移脚本一律视为已执行、不再执行。

#### Scenario: 已有库首次接入

- **GIVEN** 库中已有业务表但无 `flyway_schema_history` 表
- **WHEN** platform-service 首次以新版本启动
- **THEN** Flyway 创建 `flyway_schema_history` 并写入一条 `type=BASELINE`、`version=20261208` 的记录
- **AND** 日志输出 `Successfully baselined schema with version: 20261208` 与 `No migration necessary`
- **AND** 不执行任何业务表 DDL

#### Scenario: 全新空库首次接入

- **GIVEN** 目标库为空
- **WHEN** platform-service 启动
- **THEN** Flyway 依次执行 `V1__init.sql` 及后续脚本，一次性建成完整结构
- **AND** 建表完成后 `flyway_schema_history` 中 `version=1` 记录为 `success=1`

### Requirement: 迁移脚本的编写约束

迁移脚本 SHALL 满足以下约束，违反将导致启动失败或部署错库：

- 文件名 `V<yyyyMMdd>__<小写下划线描述>.sql`；同一天多个变更用 `V20261215.1__a.sql` 形式，MUST NOT 出现同版本号多文件
- MUST NOT 包含 `USE xxx;`（Flyway 已连接目标库，写死库名会切错库）
- MUST NOT 包含 `SET @@SESSION.SQL_LOG_BIN` / `SET @@GLOBAL.GTID_PURGED`（Flyway 事务内执行会报错）
- 文件编码 UTF-8 且无 BOM
- 建表使用 `CREATE TABLE IF NOT EXISTS`，禁止 `DROP TABLE`

#### Scenario: 同版本号多文件被拒绝

- **GIVEN** `resources/sql/` 同时存在 `V20260820__a.sql` 与 `V20260820__b.sql`
- **WHEN** 服务启动
- **THEN** Flyway 抛出 `Found more than one migration with version 20260820` 并中止启动

### Requirement: 结构基线与历史脚本的分层存放

`sql/V1__init.sql` SHALL 作为只读结构基线；已归档的历史脚本 SHALL 存放在
`resources/sql-archive/`（位于 `classpath:sql` 之外），不参与迁移执行。

#### Scenario: 归档脚本不被重复执行

- **GIVEN** `sql-archive/` 中存在 `V20260820.1__add_case_directories.sql`
- **WHEN** 服务在空库上启动
- **THEN** Flyway 只扫描 `classpath:sql`，不会读取 `sql-archive/`
- **AND** 不出现 `Table 'case_directories' already exists` 类错误

## MODIFIED Requirements

### Requirement: 部署流程不再包含手工执行 SQL

原流程要求「改 `sql/V*.sql` 需在服务器 MySQL 手工执行（先去 BOM）」。
现改为：迁移脚本随 jar/镜像发布，服务启动时由 Flyway 自动执行；
服务器部署步骤中不再包含手工 source SQL 的环节。

#### Scenario: 服务器升级

- **GIVEN** 服务器运行旧版本，库结构落后于新代码
- **WHEN** 部署新 jar 并重启 platform-service
- **THEN** Flyway 自动补齐缺失的表/列，无需人工介入
- **AND** 若迁移失败，服务不启动，避免「代码新、结构旧」的静默错误
