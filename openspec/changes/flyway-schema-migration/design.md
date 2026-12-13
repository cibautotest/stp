# Design: `flyway-schema-migration`

## 1. 版本与依赖

- Flyway 8.5.13（Spring Boot 2.7.18 的 `spring-boot-dependencies` 已管理 `flyway.version`）
- 必须额外引入 `flyway-mysql`：Flyway 8.2.1 起 MySQL 支持拆到独立模块，缺它启动报 `No database found to handle jdbc:mysql`
- `flyway-maven-plugin` 同版本显式声明（`spring-boot-dependencies` 不管理插件版本），并内嵌 `mysql-connector-java` 与 `flyway-mysql`，
  仅用于 `mvn flyway:info|validate` 手工排障，**不绑定任何生命周期**

## 2. 核心决策

### 决策 1：用 baseline 接管，不重放历史脚本

`baseline-on-migrate: true` + `baseline-version: 20261208` + `baseline-description` 说明来源。

- 非空库 + 无 `flyway_schema_history` → 建表并写入 BASELINE(v20261208)，`<= 20261208` 全部视为已执行
- 空库 → 不触发 baseline，正常执行 `V1__init.sql` 与后续脚本

理由：已有库（本地 Docker、服务器 10.3.71.x）手工执行过绝大部分脚本，重放必然因 `Duplicate column` 失败。
baseline 是唯一不碰数据、不改结构的接管方式。

**代价**：`<= baseline` 的版本号不再可用。约定新增脚本版本号必须 `> 20261208`（用当天日期天然满足）。

### 决策 2：`V1__init.sql` 用 mysqldump 快照，而不是修补原 `init.sql`

原 `init.sql` 只有 9 张表，且已被反复原地维护（含 `test_cases.execution_mode` 等后来才加的列）。
若保留「init.sql + 27 个增量脚本」链条，空库初始化必须解决两类冲突：

- 表/列在 `init.sql` 里已存在，增量脚本又 `CREATE TABLE` / `ADD COLUMN` → `already exists` / `Duplicate column`
- 6 组脚本版本号重复 → Flyway 直接拒绝（`Found more than one migration with version 20260820`）

因此改为：`mysqldump --no-data` 导出现在库（30 张表）作为 `V1__init.sql`，历史脚本整体归档。空库只需执行 1 个脚本，确定性最高。
这是业界常见的 squash 做法，历史演进由 git 与 `sql-archive/` 保留。

### 决策 3：历史脚本放 `sql-archive/`，不能留在 `sql/` 子目录

实测踩坑：把历史脚本放到 `sql/archive/` 后，Flyway 仍执行了它们（报 `Table 'case_directories' already exists`）。
原因：**Flyway 对 classpath location 是递归扫描的**（与 filesystem 行为不同），`classpath:sql` 包含 `sql/archive/`。

结论：归档目录必须完全移出 location 根，最终落位 `src/main/resources/sql-archive/`（不参与 `classpath:sql`）。

### 决策 4：去掉 `USE xxx;` 与 `SET @@SESSION.SQL_LOG_BIN`

- `USE uitest;`：Flyway 已连到 `SPRING_DATASOURCE_URL` 指向的库，脚本里写死库名会让「换库部署」（测试/生产不同库名）执行到错误的库。
- `SET @@SESSION.SQL_LOG_BIN` / `SET @@GLOBAL.GTID_PURGED`：`mysqldump` 默认输出，
  而 Flyway 在事务内执行脚本，报 `Cannot modify @@session.sql_log_bin inside a transaction`。
  在快照里删掉这 4 行（2 处 `SQL_LOG_BIN`、1 处 `GTID_PURGED`、1 处恢复语句）。
- 保留 `/*!40101 SET @OLD_... */` 这类（`character_set` / `time_zone` / `unique_checks` / `sql_mode`）在事务内合法。

### 决策 5：同版本号脚本加小数序号归档

Flyway 禁止同版本号多文件。历史脚本按「文件名排序」加序号（与原 `start-platform.bat` 的 `.sort()` 执行顺序一致）：

| 原版本 | 归档后 |
|---|---|
| 20260820 ×3 | `V20260820.1/2/3__...` |
| 20260821 ×2 | `V20260821.1/2__...` |
| 20260822 ×2 | `V20260822.1/2__...` |
| 20260824 ×2 | `V20260824.1/2__...` |
| 20261125 ×2 | `V20261125.1/2__...` |
| 20261204 ×2 | `V20261204.1/2__...` |
| 20261205 ×2 | `V20261205.1/2__...` |

归档后这些脚本不参与执行，重命名只为保持档案可读性与命名合法。

### 决策 6：保留 `flyway:info` 运维入口

容器化环境排查「到底哪些脚本执行了」需要命令行工具，故保留 plugin。
不绑定 `initialize`/`migrate` 到 lifecycle，避免 `mvn package` 时意外连库。

## 3. 配置

```yaml
spring:
  flyway:
    enabled: true
    locations: classpath:sql
    table: flyway_schema_history
    baseline-on-migrate: true
    baseline-version: 20261208
    baseline-description: 历史手工迁移基线（Flyway 接管前已由 sql/V*.sql 就地执行）
    validate-on-migrate: true
    out-of-order: false
    clean-disabled: true
```

`clean-disabled: true` 防止误触发 `flyway:clean` 清库。

## 4. 与现有启动链路的关系

- Spring Boot `FlywayAutoConfiguration` 在 `DataSource` 就绪后、MyBatis 初始化前执行，天然早于任何 Query
- 复用 Druid `DataSource`（不额外建连接池）
- `spring.quartz.job-store-type: jdbc` 需要 `QRTZ_*` 11 张表，已包含在 `V1__init.sql` 快照中，
  新环境不再需要单独记忆执行 `V20261204.1__add_quartz_tables.sql`

## 5. 风险与回滚

| 风险 | 缓解 |
|---|---|
| baseline 版本号写错导致新脚本被跳过 | 约定版本号用当天日期（`> 20261208`），并在 `flyway:info` 里核对 |
| 有人修改已执行脚本 | `validate-on-migrate: true` 启动即失败并提示 checksum mismatch；文档规定「只增不改」 |
| 容器内应用无 DDL 权限 | 需 `SPRING_DATASOURCE_USERNAME` 具备 `ALTER/CREATE`；本环境 root |
| 误执行 `flyway:clean` | `clean-disabled: true` |

回滚方式：移出 `flyway-core` 依赖 + `spring.flyway` 配置块即可回到手工模式；
已建成的 `flyway_schema_history` 表对业务无影响，可保留或删除。
数据侧无需回滚——本次变更未改任何业务表结构。
