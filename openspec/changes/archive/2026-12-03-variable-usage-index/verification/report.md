# 验收报告：变量引用索引

**结论：通过（含 2 项未覆盖：UI 交互人工回归、大规模用例压测）**

## 交付内容

| 层 | 变更 |
|---|---|
| 数据库 | `test_cases.variable_refs TEXT`（`V20261203__add_case_variable_refs.sql`） |
| 后端 | `TestCaseService`：`computeVariableRefs` / `refreshVariableRefs` / `variableUsage` / `rebuildVariableRefs`；4 个写入点挂钩（create / update / CreateAndExecute / standardizeBatch / 引擎回写脚本）；`TestCaseController` 两个新接口 |
| 前端 | `api/cases.ts` 两个接口；`VariableUsageDialog.vue`；`EnvironmentEditor` 列表「引用」列 + JSON 视图「变量引用」侧栏 + 空映射自动重建 |

## 验收结论

| 项 | 结论 | 依据 |
|---|---|---|
| 引用解析（合并 / 去重 / 保序 / 转义跳过 / 数组路径） | 通过 | `TestCaseVariableRefsTest` 5 条 |
| 保存时写入索引 | 通过 | API T6 |
| 路径 → 用例查询 | 通过 | API T7 |
| 编辑后重算（旧引用消失、`$${}` 不进索引） | 通过 | API T8 |
| 重建接口幂等 | 通过 | API T9（第二次 `updated:0`） |
| 后端全量单测 | 通过 | 175 tests, 0 失败 |
| 前端单测 + 构建 | 通过 | 110 tests, ✓ built |
| 环境无关性 | 按设计实现（按路径匹配、不传 environmentId），未单独造两套环境实测 | — |
| UI 交互 | **未覆盖** | 需部署后人工点验 |
| 大规模性能 | **未覆盖** | 设计推演，未压测 |

## 未覆盖说明

1. 列表「引用」列、JSON 侧栏、明细弹窗与跳转属视图层，`read_lints` 零错误 + 构建通过，但未自动化点击。
2. 性能结论（查询 5~20ms）基于"只读一列 600KB"的推演，开发库用例数为个位数，未在 3000 条规模下压测。

## 风险与后续

- **写入点漏挂钩会漂移**：已有幂等重建接口兜底；新增用例写入路径时需记得调用 `refreshVariableRefs`。
- **变量改名**：用例里仍是旧路径，会显示"无引用"，属预期（按文本匹配）。
- **`variable_refs` 上限 20KB**：单用例占位符极多时可能超限（已加 `@Size` 校验），实际远达不到。
