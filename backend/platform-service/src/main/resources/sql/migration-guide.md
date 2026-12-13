# 数据库表结构变更指南（Flyway）

## 一句话规则

**所有表结构变更（建表 / 加列 / 改列 / 建索引）只能新增 `V<yyyyMMdd>__<desc>.sql` 脚本，禁止再手工到数据库执行 DDL。**
服务启动时 Flyway 自动执行尚未应用的脚本。

## 目录约定

| 路径 | 用途 |
|---|---|
| `src/main/resources/sql/V1__init.sql` | 结构**基线**（30 张表快照），只读，勿改 |
| `src/main/resources/sql/V<yyyyMMdd>__<desc>.sql` | 新增变更，**唯一可改的地方** |
| `src/main/resources/sql-archive/` | Flyway 接管前的 30 个历史增量脚本，仅作追溯，不参与执行 |

`spring.flyway.locations=classpath:sql`，注意 Flyway 对 classpath 是**递归扫描**的，
所以历史脚本必须放在 `sql/` 之外（`sql-archive/`），否则会被重复执行。

## 命名与版本号

- 格式：`V<yyyyMMdd>__<小写下划线描述>.sql`，例如 `V20261215__add_case_tag.sql`
- 版本号必须 **大于当前最大版本（现为 `20261208`）**，否则会被判定为「已执行」而跳过
- 同一天多个变更用小数序号：`V20261215.1__a.sql`、`V20261215.2__b.sql`
  （Flyway **禁止**两个文件用相同版本号，会直接 `Found more than one migration with version xxx`）
- **已执行过的脚本禁止修改**：改动一个字符都会导致 checksum 校验失败、服务启动报错。
  要修正历史变更请新增一个脚本，不要改旧文件

## 执行机制

- 由 `spring.flyway`（见 `application.yml`）在服务启动、DataSource 就绪后自动执行
- **非空库 + 无 `flyway_schema_history` 表** → 以 `baseline-version: 20261208` 建立基线，
  `<= 20261208` 的脚本全部视为已执行（这就是正式环境的接管方式）
- **空库** → 执行 `V1__init.sql` 建全量结构，再按版本号顺序执行后续脚本
- 记录表：`flyway_schema_history`（每库一张）。除排障外**勿手工增删改**

## 脚本写法要求

- 建表用 `CREATE TABLE IF NOT EXISTS`，不要用 `DROP TABLE`
- **不要写 `USE xxx;`** —— Flyway 已连到目标库，写死库名会让换库部署（不同 `SPRING_DATASOURCE_URL`）失败
- **不要写 `SET @@SESSION.SQL_LOG_BIN` / `SET @@GLOBAL.GTID_PURGED`** —— Flyway 在事务内执行，会报
  `Cannot modify @@session.sql_log_bin inside a transaction`
- 文件编码 **UTF-8 无 BOM**（带 BOM 会让 MySQL 报语法错误）
- 纯数据修复类脚本（如补历史脏数据）请用 `R__` 前缀不行，仍用 `V` 版本号，并在注释里说明可重复执行

## 排障命令

```powershell
cd backend/platform-service
# 查看已执行 / 待执行 / 失败的脚本
mvn flyway:info -Dflyway.url="jdbc:mysql://localhost:3306/uitest?useSSL=false" -Dflyway.user=root "-Dflyway.password=cib@1234"
# 校验本地脚本与库中记录是否一致（checksum）
mvn flyway:validate -Dflyway.url="jdbc:mysql://localhost:3306/uitest?useSSL=false" -Dflyway.user=root "-Dflyway.password=cib@1234"
```

若出现 `Validate failed: Migration checksum mismatch`：说明有人改了已执行脚本，恢复原内容或新增修正脚本。
若出现 `Detected applied migration not resolved locally`：说明库里有记录但本地脚本被删了，把脚本找回来。

## 部署影响

- 更新 jar / 镜像即可，**不再需要手工去服务器执行 SQL**
- 需要回滚时新增「反向前进」脚本（如 `V20261216__drop_xxx_column.sql`），不要改历史脚本
- 首次接管已有库会自动建 `flyway_schema_history` 并写入 baseline 记录，属于预期行为

## 历史说明

Flyway 接入前的 30 个增量脚本（`V20260820` ~ `V20261208`）已归档到 `sql-archive/`，
内容已并入 `V1__init.sql` 快照与现有库结构，无需也不再执行。
