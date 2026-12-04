# 验收用例：变量引用索引

| # | 场景 | 步骤 / 输入 | 预期 | 覆盖点 | 代码位置 |
|---|---|---|---|---|---|
| T1 | 四字段合并 | nlp `输入 ${a.b.c} 与 ${baseUrl}`、yaml `aiInput: ${a.b.c}`、script `'${orderNo}'`、url `${baseUrl}/order` | `a.b.c\nbaseUrl\norderNo`（去重保序） | 解析 | `TestCaseService.computeVariableRefs` |
| T2 | 转义跳过 | 文本含 `$${a.b}` | `a.b` 不计入 | 扫描规则 | 同上 |
| T3 | 无占位符 | 三字段都无 `${}` | 返回 null | 兜底 | 同上 |
| T4 | 数组下标 | `${贷款[1].主贷人.姓名}` | 原样保留为一条路径 | 路径语义 | 同上 |
| T5 | 写回字段 | `refreshVariableRefs` | 实体 `variableRefs` 被赋值 | 钩子 | 同上 |
| T6 | 建用例落索引 | `POST /cases`（NLP 含两个路径、url 含 baseUrl） | 响应 `variableRefs` 三行 | 写入点 create | `TestCaseController#create` |
| T7 | 查询映射 | `GET /cases/variable-usage?projectId=` | 三条路径各映射到该用例（含 caseName / executionMode） | 查询接口 | `TestCaseController#variableUsage` |
| T8 | 更新重算 | `PUT /cases/{id}` 改 NLP 为 `${orderNo}` + `$${escaped.ref}` | `variableRefs` 变为 `orderNo\nbaseUrl` | 写入点 update | `TestCaseController#update` |
| T9 | 重建幂等 | `POST /cases/rebuild-variable-refs` 连续两次 | 第一次 `updated:1`（补齐历史用例），第二次 `updated:0` | 兜底 | `TestCaseService#rebuildVariableRefs` |
| T10 | 列表视图引用列 | 环境编辑器「环境变量」页签 | 每行显示 `N 处` / `无引用` | UI | `EnvironmentEditor` |
| T11 | 引用明细弹窗 | 点「3 处」 | 列出用例名 + 执行模式，点击新标签打开详情 | UI | `VariableUsageDialog` |
| T12 | JSON 视图面板 | 切到 JSON 视图 | 右侧列出所有叶子 + 引用数，点击弹明细 | UI | `EnvironmentEditor` |
| T13 | 环境无关 | SIT / UAT 同名 `a.b.c` | 两套环境显示相同引用数 | 口径 | 按路径匹配，不传 environmentId |

单测落点：`backend/.../TestCaseVariableRefsTest`(5)。
