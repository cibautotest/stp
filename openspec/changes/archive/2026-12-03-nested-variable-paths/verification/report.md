# 验收报告：嵌套 JSON 变量与路径占位符

**结论：通过（含 1 项明确未覆盖：浏览器端到端执行）**

## 交付内容

| 层 | 变更 |
|---|---|
| 数据库 | `environments.variables` → `LONGTEXT`（`V20261202__nested_variables.sql`）；`variable_desc`、`test_cases.params` 列保留但停止读写 |
| platform-service | 新增 `util/VariablePath`（路径解析 / 校验 / 扁平化 / `[*]` 模式 / 数组折叠）；`EnvironmentService` 嵌套校验与扁平化；`PlaceholderScanner` 宽松扫描；`ParameterService` 降为 `override > env`；`NlpParameterizationService` 纯路径化 + 数组折叠 + 模式校验；删除 `CaseParams` / `CaseParam` 与 `TestCase.params` 映射 |
| execute-service | `core/placeholder.ts` 宽松扫描 + 路径查表（渲染核心不变）；`dist` 已重建 |
| frontend | 新增 `utils/variableTree.ts`、`components/env/JsonVariableEditor.vue`；`EnvironmentEditor` 重写为双视图；`utils/placeholder.ts` 路径化（扫描 / 三态 / 逐级补全）；`placeholder-extension` 红黄标记；删除 `ParamPanel`；用例参数相关 props 与提交全部移除 |

## 验收结论

| 验收项 | 结论 | 依据 |
|---|---|---|
| 后端编译 + 全量单测 | 通过 | 168 tests，0 失败 |
| 引擎 tsc + 全量单测 | 通过 | 84 tests，0 失败 |
| 前端构建 + 工具单测 | 通过 | build 成功；63 tests，0 失败 |
| 嵌套变量 CRUD 与校验 | 通过 | API 实测 T1–T3 |
| 路径占位符解析（取值 / 非叶子 / 越界 / 语法 / 转义） | 通过 | API 实测 T4–T9 |
| 用例参数移除 | 通过 | API 实测 T10–T12（`params=NULL`、无默认值兜底） |
| 执行下发扁平路径表 | 通过 | `params_snapshot={"贷款[0].贷款编号":"1212"}` |
| 前端双视图 / 补全 / 标记 | 逻辑通过、交互未人工回归 | 纯函数单测 + build |
| 浏览器端到端执行 | **未覆盖** | 见下 |

## 未覆盖说明

执行引擎 3001 上运行的是改造前构建；按设计「平台与引擎必须同版本升级」，旧引擎会把路径占位符原样输出。本次仅验证到"平台下发正确的扁平路径表 + 引擎单测/编译通过"，浏览器端到端需在部署新版 dist 后补跑（建议用例：环境变量 `{"贷款":[{"贷款编号":"1212"}]}` + NLP `输入 ${贷款[0].贷款编号}`）。

## 风险与后续

- CODE 脚本中 `${obj.prop}` 形态的 JS 模板字符串会被当作占位符扫描（同名变量存在时会被替换）。已在 design D2 记录，字面量用 `$${...}` 转义。
- 列表视图无法表达空对象 / 空数组 / `null`：切到列表视图会提示，保存时强制引导到 JSON 视图，避免静默丢数据。
- `mysql < file` 导入本迁移需 `--default-character-set=utf8mb4`（文件含中文 COMMENT）。
