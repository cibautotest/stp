# 提案：变量引用索引（变量被哪些用例使用）

## 为什么改

环境变量是可复用的测试数据，但改一个变量的值或删一个变量时，用户不知道会影响哪些用例。目前只能全局搜索用例正文，既慢又容易漏（NLP、YAML、录制脚本里都可能出现）。

## 改什么

1. `test_cases` 新增 `variable_refs` 列：该用例 `nlp / yamlFlOW / script / url` 中出现过的 `${路径}`（去重、保持顺序、`\n` 分隔），**每次保存时重算**。
2. 新增两个接口：
   - `GET /api/platform/cases/variable-usage?projectId=` → 变量路径 → 引用它的用例列表（只读该列，精确按路径匹配）；
   - `POST /api/platform/cases/rebuild-variable-refs?projectId=` → 存量用例补齐 / 索引漂移兜底。
3. 环境变量编辑器：列表视图每行显示引用数并可点击；JSON 视图右侧增加「变量引用」面板（随内容联动），点击查看用例明细，可跳转用例详情。

**引用口径**：只与叶子路径有关，与使用哪套环境无关——SIT 与 UAT 中的同名 `a.b.c` 共享同一份引用统计。

## 影响范围

- 后端：`TestCase` 实体、`TestCaseService`（计算 / 查询 / 重建）、4 个写入点挂钩（创建、更新、批量标准化、引擎回写脚本）、`TestCaseController` 两个新接口、SQL 迁移。
- 前端：`api/cases.ts` 两个接口、`VariableUsageDialog.vue`（新增）、`EnvironmentEditor` 引用列与引用面板。
- 执行引擎：无改动。
- 数据：已有用例的 `variable_refs` 为空，可通过重建接口一次补齐。
