# 设计：嵌套 JSON 变量与路径占位符

## Context

- 现有扁平模型：`environments.variables`（TEXT）存 `{name: "value"}`，`variable_desc` 存 `{name: 描述}`；`test_cases.params` 存 `[{name, defaultValue, desc}]`。
- 占位符扫描/渲染有三份对称实现：`backend .../util/PlaceholderScanner.java`、`execute-service/src/core/placeholder.ts`、`frontend/src/utils/placeholder.ts`，测试样例逐条对应。
- 平台负责"解析"（产 `params: Map<String,String>`），引擎负责"渲染"（`worker.ts` 入口查表替换），该分工保持不变。
- 引擎渲染只做扁平表查表（`Params = Record<string,string>`），因此平台继续下发**扁平路径表**即可，渲染核心零改动。
- `environments.variables` 列类型为 `TEXT`（65535 字节），utf8mb4 下中文 3 字节/字，中文场景实际可用字符数不足 2 万，必须改 `LONGTEXT`。

## Goals / Non-Goals

**Goals**

- 变量以嵌套 JSON 对象存储，支持对象与数组任意组合（受限深度）。
- 占位符支持路径求值，只允许叶子。
- 环境变量可双视图（列表/JSON）编辑，实时校验结构冲突。
- 变量定义单一来源：只剩环境变量。

**Non-Goals**

- 值内嵌变量引用（不递归渲染，沿用现状）。
- 数组元素的稳定标识。
- 变量级敏感信息打码。

## Decisions

### D1. 存储：`environments.variables` 存嵌套对象

- 列类型改 `LONGTEXT`，上限 200KB 字符；实体 `@Size(max = 200000)`。
- 顶层必须是 JSON 对象（数组不允许）。
- **叶子保留原类型**（字符串/数字/布尔），`null` 允许但视为"无值"；解析成扁平表时统一 `String.valueOf`。
- 旧扁平数据 `{"custName":"张三"}` 本身就是合法嵌套对象，**无需迁移**；`${custName}` 照旧可用。
- 校验上限：叶子节点 ≤ 500、嵌套深度 ≤ 10、单数组长度 ≤ 200、单值长度 ≤ 1000 字符。
- **禁稀疏数组**：数组元素必须连续（`[0]`..`[n-1]`），后端反序列化后按 `List` 天然满足；前端列表视图拒绝"跳号新增"。
- `variable_desc` 列保留、代码全删（不回滚数据，不写 DROP）。

### D2. key 命名规则

- key 禁止字符：`.` `[` `]` `(` `)` `"` `'` `` ` `` `\` `$` `{` `}`。
- 允许中文、空格、全角括号；长度 1~100。
- 禁半角括号/引号/反引号等是为了降低 CODE 脚本 JS 模板字符串被误识别为占位符的概率（`` `${fmt(x)}` `` 直接不识别）；`${row.id}`、`${i}` 这类无法从语法上区分，靠"环境里无此路径 → 原样保留"兜底。

### D3. 路径语法与三态口径

```
placeholder := "$$" "{" path "}" | "$" "{" path "}"
path        := key ( "." key | "[" index "]" )*
index       := 0 | [1-9][0-9]*          // 0 起，禁负数与前后导零
扫描正则     := \$\{([^}\n]{1,200})\}    // 宽松抓内容，再做路径校验
```

三态（三处实现必须一致）：

| 情形 | 渲染 | unresolved |
|---|---|---|
| 合法路径 + 命中叶子 | 替换为 `String.valueOf(value)` | 不含 |
| 合法路径 + 未命中（不存在 / 越界 / 指向对象或数组） | 原样保留 `${...}` | 含（带原因） |
| 语法非法（空段、`[01]`、`[-1]`、超长、含 `}`/换行） | 原样保留 `${...}` | 含（带原因 `语法非法`） |

- 未解析**不阻断**保存与执行。
- `$${...}` 转义输出字面量 `${...}`，不参与解析；`$${贷款[1].x}` 同样支持。
- 单遍替换，替换进去的值不再扫描。

### D4. 解析：平台产出扁平路径表

- `EnvironmentService.variablesOf(env)` 返回 `Map<String,String>`，key 为**规范路径**（`贷款[0].主贷人.姓名`），value 为叶子字符串化结果；顶层 `baseUrl` 字段合并为 `baseUrl` 键，`variables.baseUrl` 优先。
- `ParameterService.resolve` 优先级：`override > env`（去掉 default 层）。
- `execution_record.params_snapshot` 存同一张扁平表（结构不变，旧快照兼容）。
- 引擎收到 `params` 后按路径字符串查表，命中即替换。

### D5. 前端：唯一真源 + 双视图

- 内存中的嵌套对象为唯一真源；JSON 文本与列表行都是从它派生的受控视图。
- JSON 视图：`JSON.parse` 成功才更新对象；失败只显示错误（`@codemirror/lang-json` 的 `jsonParseLinter`），**禁保存、禁切列表视图**。
- 列表视图：展开叶子路径行（`路径 | 值`），实时重建对象；空对象/空数组/`null` 叶子无法表达 → 顶部提示"请用 JSON 视图编辑"。
- 类型保真：列表视图保存时，若值字符串 == `String(原值)` 则沿用原类型，否则写字符串。
- 数组元素删除：二次确认 + 明确提示"后续 N 个元素下标前移，用例中对 `贷款[1]`~`贷款[N]` 的引用将指向不同数据"。
- 列表视图每行提供「复制 `${路径}`」按钮。

### D6. 前端：路径补全

- 光标前文本解析成「已完成路径 + 当前段」，按已输入路径逐级下降取候选。
- 对象节点选中后自动补 `.` 并续弹下一级；数组节点补 `[` 并弹出下标候选（最多 12 条）；叶子补全后自动闭合 `}`。
- 候选展示类型徽标 + 叶子当前值（截断 30 字）；过滤规则为前缀优先、其次包含、大小写不敏感。
- 编辑器只对**已闭合**的 `${...}` 做校验（红=不可用，黄=无值），未闭合跳过。

### D7. 移除用例参数

- `test_cases.params` 列保留、代码全删：`CaseParams`、`CaseParam`、`ParamPanel.vue`、`normalizeParams`、`caseParamsToJson`、`/params/resolve` 的 `params` 字段。
- 解析优先级降为 `override > env`；未设环境 = 占位符无值。
- 执行时 override 保留（`ExecuteCaseRequest.params` / `DebugExecuteRequest.params`），key 改为路径。

### D8. AI 参数化纯路径化

- system prompt 改为"变量以路径形式给出，路径本身表达业务含义"；不再有变量描述。
- **本地精确匹配**：全量扁平表按值逐字匹配（不剪枝，零 AI 成本）。
- **发给 AI 的清单**：数组折叠为第 1 组（只保留 `[0]` 分支），prompt 说明"数组元素同构，`[n]` 表示第 n+1 个元素，若文本指代第 2 个元素请输出 `贷款[1]`"。
- **校验**：把折叠后的路径数组下标泛化为 `[*]` 得到模式集合，AI 输出的路径命中任一模式即接受；命中模式但实际路径不存在仍接受（由前端标黄提示）。
- 同值多变量兜底：路径层级浅者优先 → 路径字典序（不再看描述）。

## Risks / Trade-offs

- [CODE 脚本误识别] `${row.id}` 若环境里恰好有 `row.id` 会被替换 → 文档明确 `$${...}` 转义；环境变量命名避免与脚本局部变量同名。
- [数组下标不稳定] 删除数组元素导致后续下标前移，用例引用静默指向其它数据 → 删除时二次确认并提示，不做自动重映射。
- [三处扫描实现漂移] → 同一组样例表（中文 key、数组、越界、非叶子、非法语法、转义、值含 `${}`）同时写入 Java/TS/前端测试。
- [旧引擎混部] → 部署清单强制四件套一起升级。
- [前端双视图信息不对称] 描述字段已移除，不再有此问题；但 JSON 视图中的空容器在列表视图不可编辑，靠提示引导。

## Migration Plan

1. 执行 `V20261201b__nested_variables.sql`（去 BOM）：`environments.variables` → `LONGTEXT`。
2. 部署顺序：SQL → platform-service jar → execute-service dist → 前端 dist。
3. 存量体检（可选）：`SELECT id,name,params FROM test_cases WHERE deleted=0 AND params IS NOT NULL AND params<>'' AND params<>'[]';` 确认是否有用例依赖用例参数默认值，需人工迁到环境变量。
4. 回滚：前端回退即不再产生路径占位符；后端回退后 `LONGTEXT` 列与废弃列闲置；引擎回退后路径占位符原样执行（可见失败，不损坏数据）。
