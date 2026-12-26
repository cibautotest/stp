# 验收用例清单

| 用例 | 覆盖点 | 位置 |
|---|---|---|
| 在首位/中间/末尾插入步骤 | `insertStep` 插入位置正确且不修改原数组 | `frontend/src/utils/stepBubbles.test.ts` |
| 非法/越界位置收敛 | 负数收敛到首位、超出收敛到末尾、空列表可插入 | `frontend/src/utils/stepBubbles.test.ts` |
| 气泡按钮 | 详情/创建页可编辑气泡显示「+ 上方」「+ 下方」，插入后聚焦编辑 | `frontend/src/components/common/StepBubbles.vue`（人工走查） |
| 只读场景 | 优化工作台 `editable=false` 不显示编辑按钮 | `frontend/src/components/common/StepBubbles.vue` |
