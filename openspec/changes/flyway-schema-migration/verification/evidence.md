# 验证证据：`flyway-schema-migration`

## 1. 编译

```
cd backend && mvn -q -pl platform-service -am compile -DskipTests
MVN_EXIT=0
```

## 2. 空库全量建库（FW-02 / FW-03）

临时库 `uitest_flyway_probe`（启动前 0 张表），`--server.port=18081`：

```
2026-12-13 15:06:55 INFO  o.f.core.internal.command.DbMigrate - Current version of schema `uitest_flyway_probe`: << Empty Schema >>
2026-12-13 15:06:55 INFO  o.f.core.internal.command.DbMigrate - Migrating schema `uitest_flyway_probe` to version "1 - init"
2026-12-13 15:06:57 INFO  o.f.core.internal.command.DbMigrate - Successfully applied 1 migration to schema `uitest_flyway_probe`, now at version v1 (execution time 00:01.404s)
2026-12-13 15:06:59 INFO  c.s.platform.PlatformApplication - Started PlatformApplication in 10.29 seconds
```

建库结果：

```
select count(*) from information_schema.tables where table_schema='uitest_flyway_probe';
-> 31                                  （30 张业务表 + flyway_schema_history）

select installed_rank,version,description,success from uitest_flyway_probe.flyway_schema_history;
-> 1  1  init  1

select count(*) from information_schema.columns
 where table_schema='uitest_flyway_probe' and table_name='environments'
   and column_name in ('default_login_method_id','variable_sources');
-> 2                                   （两个新列都在）
```

## 3. 存量库 baseline 接管（FW-04 / FW-05）

`SPRING_DATASOURCE_URL` 指向现有 `uitest`，`--server.port=18082`：

```
2026-12-13 15:07:39 INFO  o.f.core.internal.command.DbValidate - Successfully validated 1 migration (execution time 00:00.034s)
2026-12-13 15:07:40 INFO  o.f.c.i.s.JdbcTableSchemaHistory - Creating Schema History table `uitest`.`flyway_schema_history` with baseline ...
2026-12-13 15:07:40 INFO  o.f.core.internal.command.DbBaseline - Successfully baselined schema with version: 20261208
2026-12-13 15:07:40 INFO  o.f.core.internal.command.DbMigrate - Schema `uitest` is up to date. No migration necessary.
2026-12-13 15:07:42 INFO  c.s.platform.PlatformApplication - Started PlatformApplication in 9.734 seconds
```

历史表内容（中文描述完整，`hex(substr(description,1,6)) = E58E86E58FB2` 即「历史」）：

```
installed_rank  version   description                                             type      success
1               20261208  历史手工迁移基线（Flyway 接管前已由 sql/V*.sql 就地执行）  BASELINE  1
```

业务表数量未变化：`select count(*) ... table_schema='uitest'` → 31（30 业务 + 新增 history）。

## 4. 增量脚本自动执行（FW-06）

临时新增 `V20261213__flyway_selftest.sql`（`CREATE TABLE IF NOT EXISTS _flyway_selftest`），`--server.port=18083`：

```
2026-12-13 15:08:48 INFO  o.f.core.internal.command.DbMigrate - Migrating schema `uitest` to version "20261213 - flyway selftest"
2026-12-13 15:08:48 INFO  o.f.core.internal.command.DbMigrate - Successfully applied 1 migration to schema `uitest`, now at version v20261213 (execution time 00:00.099s)
2026-12-13 15:08:50 INFO  c.s.platform.PlatformApplication - Started PlatformApplication in 8.892 seconds
```

随后清理（脚本文件、`_flyway_selftest` 表、`flyway_schema_history` 中 `version=20261213` 的记录），
清理后 `sql/` 只剩 `migration-guide.md` + `V1__init.sql`，history 只剩 baseline 一条。

## 5. 清理后一致性（FW-07）

```
2026-12-13 15:14:30 INFO  o.f.core.internal.command.DbValidate - Successfully validated 2 migrations (execution time 00:00.055s)
2026-12-13 15:14:30 INFO  o.f.core.internal.command.DbMigrate - Schema `uitest` is up to date. No migration necessary.
2026-12-13 15:14:35 INFO  c.s.platform.PlatformApplication - Started PlatformApplication in 14.659 seconds
```

## 6. 过程中发现并修复的三个真实问题

| 问题 | 报错原文 | 处置 |
|---|---|---|
| 同版本号多文件 | `Found more than one migration with version 20260820` | 7 组共 15 个历史脚本加小数序号 |
| classpath 递归扫描 | `Table 'case_directories' already exists`（脚本在 `sql/archive/` 仍被执行） | 归档目录整体移到 `resources/sql-archive/` |
| dump 会话变量 | `Cannot modify @@session.sql_log_bin inside a transaction` | 从 `V1__init.sql` 删除 `SQL_LOG_BIN` ×2、`GTID_PURGED` ×1、恢复语句 ×1 |
| init.sql 与增量脚本重复列 | `Duplicate column name 'execution_mode'` | 放弃「init.sql + 增量链」，改为 mysqldump 完整快照作为 V1 |

## 7. 启动脚本编码校验（FW-11）

`start-platform.bat` 以 GBK（`Encoding.GetEncoding(936)`）读写，改造后已验证：

```
rem JDK 11（enforcer 强制要求 [11,12)，安装于 D 盘，勿改用其他版本）
set JAVA_HOME=D:\jdk-11
```

JDK 路径保持本地值未被覆盖；删除的是 `node -e "...init.sql..."` 与 `"%MYSQL_EXE%" ... -e "source %MERGED_SQL:\=/%"` 两段。

## 8. 临时资源清理

- `DROP DATABASE uitest_flyway_probe`（exit=0），`select schema_name like 'uitest%'` 只剩 `uitest`
- `$env:TEMP\flyway_*.out|err` 已删除
- 验证用的 18081/18082/18083/18084 端口进程已全部停止
