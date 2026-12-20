# Design: 项目执行方式优先于个人执行机地址

## Context

`ExecutionDispatcher.resolveRoute(userId, projectId)` 是全部执行入口的唯一路由分支点。旧规则（`managed-node-scheduling` D1）：

```
user.executeServiceUrl 非空        → LOCAL
否则 project.execution_mode=LOCAL   → LOCAL
否则（PLATFORM）                    → PLATFORM
```

问题：项目显式设为 `PLATFORM` 时，只要用户个人设置里填过执行机地址，仍会被路由到本地。

## Decisions

### 新判定顺序

```
project.execution_mode = LOCAL     → LOCAL（忽略个人地址，走本地链路）
project.execution_mode = PLATFORM  → PLATFORM（忽略个人地址，走平台节点）
项目未设置 / 无项目上下文          → 回退：user.executeServiceUrl 非空则 LOCAL，否则 PLATFORM
```

- 走本地链路时，执行机地址仍由 `ExecuteServiceUrlResolver.resolve(userId, projectId)` 按"用户级 > 项目级"解析，个人执行机地址继续保留作用（项目选用本地执行机时优先用个人地址）。
- 项目 `execution_mode` 为空（历史/异常数据）时保留旧回退语义，避免未设置执行方式的项目因个人地址从"能跑本地"变成"走平台节点"。
- 数据库列 `projects.execution_mode` 非空且有默认值（新建项目 `PLATFORM`），正常数据不会落入回退分支。

### 备选方案

- 不保留个人执行机地址：不做，用户明确要求保留。
- 只在项目为 LOCAL 时用个人地址：等价于上述规则（个人地址只在本地链路的地址解析中生效）。

## 改动清单

| 层 | 文件 | 改动 |
|---|---|---|
| 后端 | `backend/platform-service/src/main/java/com/smarttesting/platform/service/ExecutionDispatcher.java` | `resolveRoute` 先看项目 `execution_mode`，未设置时回退个人地址 |
| 后端单测 | `backend/platform-service/src/test/java/com/smarttesting/platform/service/ExecutionDispatcherTest.java` | 更新 U1 判定矩阵测试（12 条） |
| 前端 | `frontend/src/views/project-settings/index.vue` | 项目设置"执行方式"说明文案改为项目优先 |
| 文档 | `docs/执行节点纳管-部署与使用说明.md`、`docs/执行节点纳管-实施进度汇报.md` | 优先级规则与 FAQ 同步 |
