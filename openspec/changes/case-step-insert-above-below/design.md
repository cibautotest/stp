# 设计说明：指定步骤上方/下方插入步骤

## 纯函数

`insertStep(steps, at, step)`：返回新数组，不修改原数组；`at` 经 `Math.trunc` 后收敛到 `[0, steps.length]`，非有限数时插入末尾。

## 组件交互

- 气泡悬浮操作区在原上移/下移/删除之前增加两个链接按钮：
  - `+ 上方`：`insertAt(index)`，新步骤插在当前步骤之前；
  - `+ 下方`：`insertAt(index + 1)`，新步骤插在当前步骤之后。
- `createStep()` 统一创建空白步骤（操作类型规则与末尾添加一致：现有气泡都无 method 时新步骤也不标 method），`insertAt` 插入后调用 `startEdit(step.id)` 聚焦新步骤编辑器。
- 末尾「+ 添加步骤」复用 `insertAt(modelValue.length)`，行为与原实现一致。
- 新步骤为空时 `stepsToNlp` 自动忽略，用户输入内容后才写入 NLP；插入后原有的步骤文本、操作类型和上下文不受影响。
