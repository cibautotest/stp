# 验收报告：`flyway-schema-migration`

## 结论

**通过（用户侧接口回归待确认）**。

Flyway 已接管 platform-service 的表结构同步：

1. 现有库 `uitest` 已完成 baseline（`version=20261208`，`type=BASELINE`），历史 30 个脚本标记为已执行，业务表结构零改动
2. 空库可由 `V1__init.sql` 一次建成 31 张表，应用正常启动
3. 新增 `V<yyyyMMdd>__*.sql` 在服务启动时自动执行（已用 `V20261213` 自检验证并清理）
4. 规则已写入 `AGENTS.md`（3.1.1 节）与 `.codebuddy/rules/项目架构与开发规范.mdc`
5. `start-platform.bat` 不再手工建表，GBK 编码与本地 JDK 路径保持不变

## 验收项对照

| 需求 | 状态 | 证据 |
|---|---|---|
| 后端接入 Flyway | 完成 | `pom.xml`（flyway-core / flyway-mysql / flyway-maven-plugin）+ `application.yml`（`spring.flyway`），编译 exit 0 |
| 现有脚本标记为已执行 | 完成 | `Successfully baselined schema with version: 20261208`；history 表仅 1 条 BASELINE 记录 |
| 后续变更必须走 Flyway | 完成 | `AGENTS.md` 3.1.1；`.codebuddy/rules` 迁移条目；`sql/migration-guide.md` 重写 |
| 空库可部署 | 完成 | 临时库 0 → 31 张表，`Successfully applied 1 migration`，应用启动成功 |

## 遗留与风险

1. **用户侧接口回归未由我执行**：`/api/platform/nlp/stats?days=30` 与 `/api/platform/environments?projectId=...` 需要登录态（我调用仅 403），
   请在页面刷新确认；数据库层面已用等价 SQL 验证通过（`environments` 2 行、`nlp_optimize_record` 0 行，均无异常）。
2. **服务器 `10.3.71.x` 未验证**：首次部署新版本时请查看启动日志，预期出现
   `Creating Schema History table ... with baseline` 与 `Successfully baselined schema with version: 20261208`。
3. **本地 `stp-platform` 容器仍是旧镜像**：需要重新 build 镜像并重启才会加载 Flyway。
   注意现有 `uitest` 库已 baseline，重启不会重复建表。
4. **`sql-archive/` 会随 jar 打包**（约 200 KB），对运行无影响；如需减小包体积可后续排除。

## 下一步

- 部署：重建 `stp-platform` 镜像 → 重启容器 → 看启动日志确认 baseline 一次
- 提交：按项目规范 `feat(platform): 接入 Flyway 表结构版本管理并重建结构基线`，由用户确认后执行
