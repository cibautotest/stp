# Proposal: create-page-simplify

## 为什么改

创建页（`views/create/index.vue`）把"描述用例""编辑脚本""调试执行"三件事堆在一页：左侧表单 + 右侧脚本 / YAML / Playwright 三块编辑区，外加执行方式切换、有头调试、生成脚本、运行日志、创建并执行等入口。实际使用中用户只需要把自然语言步骤写清楚，脚本由平台生成，调试和执行在详情页完成。页面因此显得重，主流程（描述 → 优化 → 创建）被大量次要控件淹没。

同时有两个具体问题：

1. **AI 优化与创建是两条互不相干的路径**：原来的"AI 参数化"是独立弹窗，创建时不做任何优化，用户写得不规范的步骤会原样落库，后续标准化、脚本生成的质量都受影响
2. **登录方式与环境割裂**：登录方式单独一个下拉，和"执行环境"没有关联；环境已经有"默认登录账户"的能力（后端 `Environment.defaultLoginMethodId`），但创建页不用它

## 改什么

- 创建页精简为**单栏**：用例名称 / 所属目录（下拉末尾可"新增目录"）/ 用例描述 / 执行环境 / 登录账户 / 目标网址 / 测试指令（NLP），底部只留 **替换预览 / AI 优化 / 创建** 三个按钮
- **登录方式并入执行环境**：选了环境后自动带出该环境的默认登录账户，用户可随时切换为其它账户、"不用登录"或就地新建账号
- **点"创建"先展示优化后的步骤气泡，确认后才落库**：创建走统一 NLP 优化服务的 `rewrite` 模式；"AI 优化"按钮走 `full` 模式（步骤优化 + 参数化）
- 步骤气泡可直接修改（改文本 / 上移下移 / 删除 / 新增），修改结果即落库的 NLP 文本（一步一行）
- 移除：右侧脚本 / YAML / Playwright 编辑区、执行方式切换、有头调试、生成脚本、运行日志、创建并执行、独立的 AI 参数化入口、YAML 创建入口

## 影响范围

- 仅前端：`views/create/index.vue`（整文件重写）、新增 `api/nlp.ts`、`utils/stepBubbles.ts`、`utils/loginAccount.ts`、`components/common/StepBubbles.vue`；`api/cases.ts` / `stores/cases.ts` 的创建参数补充 `environmentId` / `url` / `executionMode` / `nlpOptimized`；`types/index.ts` 的 `Environment` 补 `defaultLoginMethodId`
- 顺带修复布局层缺陷：`components/layout/MainLayout.vue` 在直接刷新页面时不加载项目列表（见 design.md）
- 无后端、引擎、插件、数据库改动（后端统一优化接口、环境默认账户、`test_cases.environment_id` / `url` 均为既有能力）
- 详情页的脚本 / YAML / Playwright 面板**保持现状**（详情页重构是后续变更）

## 不做什么

- 不改后端优化服务的参数化规则（只对与环境变量值精确匹配的字面量自动替换，语义候选仅作建议）
- 不做流式优化；思考型模型仍然需要等待（实测 30~90 秒），本次只把等待时长、超时与提示做准确
- 不动 `stores/cases.ts` 的 `runCaseAsync` 与 `ExecutionTerminal` 组件（原"创建并执行 / 调试"的落点，创建页不再引用；是否删除在列表页"有头调试"时一并决定）
