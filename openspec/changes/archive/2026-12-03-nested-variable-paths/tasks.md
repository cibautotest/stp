# 任务：嵌套 JSON 变量与路径占位符

## 1. 后端基础（M1）

- [x] 1.1 新增 `util/VariablePath.java`：路径解析（key/`.`/`[n]`）、合法性校验、扁平化（嵌套对象 → `path→String`）、按路径取值、`[*]` 模式生成与匹配；JUnit 覆盖合法/非法/越界/非叶子样例
- [x] 1.2 `EnvironmentService`：`normalizeVariables` 改为嵌套校验（顶层对象、key 字符集、深度/叶子数/数组长度/值长度），`variablesOf` 改为扁平化输出，删除 `normalizeVariableDesc` / `pruneVariableDesc` / `variableDesc` 相关逻辑
- [x] 1.3 `entity/Environment` 删除 `variableDesc` 字段，`variables` 的 `@Size` 调整到 200000
- [x] 1.4 `PlaceholderScanner` 重写：宽松扫描 + 路径三态（命中/未命中/语法非法），`names()` 返回路径，`unwrap()` 输出未解析原因
- [x] 1.5 `ParameterService`：去掉 `declared/default` 层，优先级降为 `override > env`，`Resolution` 增加 `unresolvedReasons`
- [x] 1.6 删除 `CaseParams.java`、`model/CaseParam.java`、`TestCaseService.normalizeParams`、`ParameterResolveRequest.params`；`TestCaseController` 停止读写 `params`
- [x] 1.7 SQL 迁移 `V20261209__nested_variables.sql`：`environments.variables` → LONGTEXT；`variable_desc` 注释标记废弃
- [x] 1.8 `mvn -q -pl platform-service -am compile -DskipTests` 通过；相关单测 red→green

## 2. 后端 AI 参数化（M1）

- [x] 2.1 `NlpParameterizationService`：system prompt 改为路径语义；`descriptionsOf` 删除
- [x] 2.2 精确匹配：全量扁平表（不剪枝）
- [x] 2.3 AI 变量清单：数组折叠为第 1 组（`foldArrays` 纯函数）+ prompt 说明数组同构
- [x] 2.4 AI 输出校验：`[*]` 模式匹配替代 `vars.containsKey`
- [x] 2.5 `chooseFallback` 改为路径层级浅者优先 → 字典序
- [x] 2.6 单测覆盖折叠与模式匹配

## 3. 执行引擎（M1）

- [x] 3.1 `core/placeholder.ts` 重写扫描与渲染（路径三态、转义、不递归）
- [x] 3.2 Vitest：与 Java 同一组样例表
- [x] 3.3 `npx tsc` 通过

## 4. 前端环境编辑器（M2）

- [x] 4.1 新增 `components/env/JsonVariableEditor.vue`（CodeMirror 6 + lang-json + lint，格式化/错误计数）
- [x] 4.2 `utils/variableTree.ts`：嵌套对象 ↔ 叶子路径行（`flattenLeaves` / `applyRow` / 路径冲突检测 + 详尽报错）
- [x] 4.3 `EnvironmentEditor.vue` 重写为双视图（基本信息系统 / 环境变量列表 / 环境变量 JSON），删除描述列，加数组删除二次确认与「复制 `${路径}`」
- [x] 4.4 `package.json` 加 `@codemirror/lang-json`
- [x] 4.5 `read_lints` 零错误

## 5. 前端占位符链路（M3）

- [x] 5.1 `utils/placeholder.ts` 路径化：扫描、三态校验、`resolvePreview`、候选（逐级）
- [x] 5.2 `placeholderQueryAt` 重写为路径上下文解析；`completePlaceholder` 支持自动续接 `.` / `[`
- [x] 5.3 `PlaceholderEditor` / `placeholder-extension`：已闭合占位符红黄标记 + 悬停原因
- [x] 5.4 删除 `ParamPanel.vue` 及创建页/详情页入口；`ExecuteConfirmDialog` 去掉默认值来源；`usePlaceholderSuggestions` 去掉用例参数
- [x] 5.5 纯函数单测更新（`placeholder.test.ts`）+ 新增 `variableTree.test.ts`
- [x] 5.6 `read_lints` 零错误、`npm run build` 通过

## 6. 验证与证据

- [x] 6.1 API 实测：创建嵌套变量环境、非法 key 拒绝、`/params/resolve` 返回路径值与原因、执行请求下发扁平表
- [ ] 6.2 端到端：建嵌套变量 → 脚本写 `${贷款[0].贷款编号}` → 执行并确认渲染值（**待新版引擎 dist 部署后补跑**；当前 3001 跑的是改造前构建）
- [x] 6.3 `verification/test-cases.md` / `evidence.md` / `report.md` 落盘
