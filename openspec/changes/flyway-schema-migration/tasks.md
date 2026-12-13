# Tasks: `flyway-schema-migration`

## 1. 依赖与配置

- [x] 1.1 `platform-service/pom.xml` 新增 `flyway-core`、`flyway-mysql`（版本由 Spring Boot 2.7.18 管理）
- [x] 1.2 `platform-service/pom.xml` 新增 `flyway-maven-plugin`（`${flyway.version}`，内嵌 mysql 驱动，不绑生命周期）
- [x] 1.3 `application.yml` 新增 `spring.flyway`：`locations=classpath:sql`、`baseline-on-migrate=true`、`baseline-version=20261208`、`validate-on-migrate=true`、`out-of-order=false`、`clean-disabled=true`

## 2. 脚本基线化

- [x] 2.1 用 `mysqldump --no-data` 导出现有库 30 张表结构，生成新的 `sql/V1__init.sql`
- [x] 2.2 从快照中移除 `USE xxx;` 与 `SET @@SESSION.SQL_LOG_BIN` / `SET @@GLOBAL.GTID_PURGED` 共 4 行
- [x] 2.3 快照头部补充「只读基线」说明注释
- [x] 2.4 30 个历史增量脚本 `git mv` 到 `src/main/resources/sql-archive/`（位于 `classpath:sql` 之外）
- [x] 2.5 冲突版本号加小数序号（20260820/20260821/20260822/20260824/20261125/20261204/20261205 共 15 个文件）
- [x] 2.6 重写 `sql/migration-guide.md` 为 Flyway 规范（原文档描述的是已不存在的 `DataMigrationRunner`）

## 3. 启动脚本改造

- [x] 3.1 `start-platform.bat`（GBK 编码）删除 `node` 合并 `init.sql + V*.sql` 与 `source` 执行段
- [x] 3.2 保留 `CREATE DATABASE IF NOT EXISTS`，空库改为提示「由 Flyway 在服务启动时自动建表」
- [x] 3.3 同步更新脚本内「流程」「[1/7] 检查数据库」提示文案

## 4. 规则与文档

- [x] 4.1 `AGENTS.md` 技术栈行：把「未使用 Flyway」改为已使用 Flyway 8.5.13
- [x] 4.2 `AGENTS.md` 新增 3.1.1 节「数据库表结构变更（Flyway，强制）」
- [x] 4.3 `AGENTS.md` 目录树、部署清单、过时条目三处同步
- [x] 4.4 `.codebuddy/rules/项目架构与开发规范.mdc` 迁移条目改为 Flyway 规则

## 5. 验证

- [x] 5.1 `mvn -q -pl platform-service -am compile -DskipTests` 通过
- [x] 5.2 空库（临时库）启动 → `V1__init.sql` 一次建成 31 张表（30 业务 + `flyway_schema_history`），应用启动成功
- [x] 5.3 现有库 `uitest` 启动 → `Successfully baselined schema with version: 20261208`，`No migration necessary`，应用启动成功
- [x] 5.4 增量脚本验证：临时加 `V20261213__flyway_selftest.sql` → 启动自动执行并建表；确认后清理脚本、表与历史记录
- [x] 5.5 清理后再次启动 → `Successfully validated 2 migrations`，无 missing migration 报错
- [x] 5.6 验证资产归档到 `verification/`（test-cases / evidence / report）

## 6. 待用户确认

- [ ] 6.1 是否提交并推送本次变更（含 `start-platform.bat` 的 GBK 改造）
- [ ] 6.2 服务器 `10.3.71.x` 发布时观察首次启动日志（预期输出 `Successfully baselined schema with version: 20261208`）
