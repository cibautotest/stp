# 验收结论报告

**变更**：`local-runtime-stability`（本地运行环境治理）
**日期**：2026-11-30
**结论**：通过（含 3 项未实测项，见下）

## 已验证

| 范围 | 结论 | 证据 |
|---|---|---|
| MySQL 容器化 | 通过 | `stp-mysql` healthy，3306 可连，13 张表 / 31 项结构校验（evidence.md DB-01~08） |
| bat 数据库段 | 通过 | 容器运行中 / 已停止两场景均自动拉起并通过校验 |
| bat JDK 探测 | 通过 | 本机回退 `JAVA_HOME` + `-Denforcer.skip`；三模块编译 exit 0（DB-09） |
| 浏览器泄漏 | 通过 | 启动段失败 / 执行超时后引擎 Chrome 进程均为 0（ENG-01/02） |
| 启动清理 | 通过 | 残留目录删除、报告保留（ENG-03） |
| 日志滚动与保留 | 通过 | 按天文件落盘；过期文件删除（ENG-04/05） |
| 单测 / 类型检查 | 通过 | 18/18；tsc 0 错误（ENG-06/07） |
| 后端编译 | 通过 | `mvn compile` exit 0（LOG-03） |

## 未实测项

1. **优雅退出（SIGINT/SIGTERM）**：Windows 下无法以信号方式触发处理器，需在真实控制台用 Ctrl+C 验证浏览器是否随引擎关闭。
2. **后端请求日志降噪**：仅完成代码修改与编译，未启动 platform-service 观察 INFO 级别输出。
3. **完整 `start-platform.bat` 端到端**：数据库段与 JDK 探测段分别实测；整条启动链路（Eureka / Gateway / Platform / 引擎 / 前端）未跑。

## 遗留与建议

- `execute-service` 的 `@midscene/*` 位于 devDependencies，`npm ci --omit=dev` 后引擎无法启动；`start` 脚本含 `chcp 65001` 仅 Windows 可用。本次未改（超出范围）。
- 开发模式（`LOG_LEVEL=debug`，`tsx watch`）仍写单个 `execute-service.log` 且不滚动；该模式为短生命周期进程，未改。
- `_tmp_<pid>_<hash>` 目录由 Midscene 在模块加载时按进程创建，`tsx watch` 每次热重启都会新增一个；当前仅在引擎启动时清理，长会话内仍会累积（均为空目录，不占空间）。
- 规则文档中"JDK 11 安装在 `D:\jdk-11`"与本机不符（无 D 盘），建议更新「项目架构与开发规范」第七节。
