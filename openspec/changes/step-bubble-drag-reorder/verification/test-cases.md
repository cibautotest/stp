# 测试用例清单

## 单元测试

文件：`frontend/src/utils/stepBubbles.test.ts`

| 用例 | 输入 | 预期 |
|---|---|---|
| 向下拖放到目标前 | `dropStep([a,b,c,d], 0, 2, 'before')` | `[b,a,c,d]` |
| 向下拖放到目标后 | `dropStep([a,b,c,d], 0, 2, 'after')` | `[b,c,a,d]` |
| 向上拖放到目标前 | `dropStep([a,b,c,d], 3, 1, 'before')` | `[a,d,b,c]` |
| 向上拖放到目标后 | `dropStep([a,b,c,d], 3, 1, 'after')` | `[a,b,d,c]` |
| 拖到原位 / 原相邻位置 | `from=1,over=1`、`0,1 before`、`1,0 after` | 原顺序且不改原数组 |
| 越界 | `from=-1`、`over=4` | 原顺序 |

## 类型与静态检查

- `cd frontend && npx vue-tsc --noEmit`：零错误
- `ReadLints` 检查 `StepBubbles.vue`、`stepBubbles.ts`、`stepBubbles.test.ts`：零诊断

## 端到端验收

环境：前端 Vite `:3000`、网关 `:8080`、platform-service `:8081`、execute-service `:3001`。

| 用例 | 步骤 | 预期 |
|---|---|---|
| 详情页向下拖动并保存 | API 创建 4 行 NLP 的探测用例 → 浏览器登录态打开 `/#/detail/{id}` → 按住第 1 个气泡左侧手柄拖到第 3 个气泡下半区 → 松手 → 点击「保存」 | 拖动中来源气泡带 `is-dragging`、目标带 `is-drop-after`；松手后顺序为 2,3,1,4；保存提示「保存成功」；`GET /api/platform/cases/{id}` 的 `nlp` 行顺序与气泡一致 |
| 收尾清理 | 删除探测用例、临时脚本、截图并关闭临时 dev server | 探测数据与临时文件不存在 |
