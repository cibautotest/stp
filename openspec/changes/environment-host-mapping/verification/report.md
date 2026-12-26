# Report: environment-host-mapping

## 结论：通过

功能已按设计实现，并满足项目完成定义（功能开发 + 编译通过 + 基础单测通过 + 前端改动文件零诊断错误；按约定不做 API/端到端实测）。

## 覆盖核对

- 环境表独立字段 `host_mapping`（Flyway `V20261224__add_environment_host_mapping.sql`，UTF-8 无 BOM）✅
- 严格校验（仅 IPv4、域名规范化/小写、拒绝 `localhost` / `*.localhost` / `host.docker.internal` / `127.0.0.0/8`、去重、上限 100）✅
- 派发时快照（不依赖占位符；执行已有用例路径与调试路径）✅
- 作业载荷 `extraHosts` 按 seq 合并、先入队者优先并告警 ✅
- node-agent 防御性过滤并逐条 `--add-host` ✅
- 环境编辑器"域名解析"独立页签（编辑、校验、保存/清除、左侧条目数、生效范围提示）✅

## 未验证项 / 已知限制

- 未做端到端容器实测（按用户明确约定的完成定义省略）；实际容器内 `/etc/hosts` 解析效果依赖节点 Docker 20.10+ 与 agent 升级。
- **所有执行节点需同步升级 node-agent**：旧版 agent 会静默忽略 `extraHosts`，不产生显式报错（按评审决定不做版本门禁）。
- 容器内 `127.0.0.0/8` 指向容器自身，已在保存校验与前端提示中拒绝；映射目标必须是容器网络可达的 IPv4。
- 同一作业混合多环境且同名域名映射不同 IP 时按先入队用例生效，冲突在平台日志告警。

## 部署清单

| 改动层 | 部署产物 |
|---|---|
| `backend/platform-service`（含 Flyway 脚本） | 重新打包 platform-service jar，启动时 Flyway 自动执行 `V20261224__add_environment_host_mapping.sql` |
| `frontend/src` | 重新构建 dist |
| `node-agent` | 重新打包并逐节点升级 agent（关键） |
| `execute-service` | **无需重建执行镜像**（`src/**` 无改动，仅测试文件新增；`hostMapping` 由 zod 自动忽略） |
