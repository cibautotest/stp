# Proposal: case-detail-run-log

## 为什么改

- **详情页看不到执行过程**：点"执行"后只有按钮转圈和最后一条提示，中间在登录、在哪一步、引擎返回了什么原始报错都看不到；排障只能去报告中心或翻日志文件
- **"AI 参数化"只是半成品**：只在选了环境时可用，且只处理"把写死的数据换成变量"；而创建页已经用上了统一的 AI 优化（步骤优化 + 参数化）+ 步骤气泡，两套交互并存
- **环境默认账户在前端没有落地**：后端已支持"环境配一个默认登录账户"（`environment-default-login`），但环境配置弹窗没有入口；详情页、列表页也只认用例直绑的账户，依赖环境默认账户的用例被显示成"免登录"，详情页还要求必须填目标网址才能保存——与创建页的规则矛盾
- **创建页精简后没有"看着浏览器跑"的入口**：有头调试随创建页重写一起移除，需要一个新的落点

## 改什么

1. **运行日志面板**（详情页 + 列表页共用）：执行时自动展开，实时显示 提交 → 引擎进度 → 结论；过程日志来自引擎的 SSE 进度流，结论仍以状态轮询为准
2. **详情页"AI 参数化"改为"AI 优化"**：调用统一优化服务 `full` 模式，结果以可编辑的步骤气泡展示，应用后写回测试描述；不再要求先选环境
3. **环境弹窗"基本信息"增加 登录类型 / 默认账户**：登录类型由默认账户的类型推出，可就地切换或新建账号
4. **生效登录账户的口径统一**：用例直绑 > 所选环境的默认账户 > 无。详情页与列表页按这个口径显示登录方式；详情页的目标网址只在"没有生效登录账户"时必填（与创建页一致）
5. **列表页增加"有头调试"**：弹出浏览器窗口执行已保存的用例，过程显示在运行日志里

## 影响范围

- 仅前端（含开发代理配置）：`views/detail/index.vue`、`views/cases/index.vue`、`components/detail/CaseMetaBar.vue`、`components/env/EnvironmentEditor.vue`、`components/common/{ExecutionTerminal,NlpOptimizeDialog,OptimizeNotes}.vue`、`composables/useExecutionRunLog.ts`、`utils/{executionLog,loginAccount}.ts`、`vite.config.ts`
- 创建页只做了一处等价替换：优化结果标记改用共用组件 `OptimizeNotes`
- **删除**被取代的旧参数化前端代码：`ParameterizeDialog.vue`、`api/parameterization.ts`、`utils/parameterize.ts` 及其单测（后端接口不动，代码可从 git 历史找回）
- 无后端、引擎、数据库改动

## 不做什么

- 不做流式的 AI 优化（仍需等待 1~2 分钟）
- 不给环境新增"登录类型"字段：环境只保存默认账户引用，登录类型是推导值
- 不做执行中取消：引擎只对排队中的任务支持取消，运行中的无法取消（见 `execution-polling-unify` 的记录）
