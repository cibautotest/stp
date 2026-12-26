# Design: case-step-context-compact

## 结构改动

- 新增 `hasStepMeta(step)` 判定气泡头部是否需要渲染：`step.method`、批量填写、动态、待确认 / 需人工检查标签、只读模式且步骤有上下文（`.bubble-flag.is-context`）任一成立才渲染 `.bubble-head`。
- `.bubble-head` 内只保留标签类内容，不再放上下文按钮与步骤操作按钮。
- 新增 `.bubble-tools`（`position: absolute; top: 6px; right: 8px; z-index: 2`）承载：
  - 上下文按钮（仅 `canEditContext` 时显示）：`el-button link size="small"`，固定 20×20px、图标 13px、无文字，title 为「为此步骤添加补充上下文（不作为业务步骤描述）」/「编辑此步骤的补充上下文」，`has-context` 时图标为主色。
  - `.bubble-actions`：原上移 / 下移 / 删除图标按钮，保持 `gap: 2px`。
- 显示时机：`.bubble:hover .bubble-tools`、`.bubble:focus-within .bubble-tools` 或 `.bubble-tools.is-visible`（编辑步骤描述 / 编辑上下文时）显示为 `opacity: 1`；其余时间透明且不参与布局高度。

## 效果与边界

- 普通步骤（无 method / 无标记）的 `.bubble-head` 不再渲染：序号圆圈（22px）与描述文本首行顶部对齐，气泡高度由 89px 降至 67px（同一测试步骤，1440 宽度下）。
- 带标签的步骤仍保留头部标签行，布局与原设计一致；操作区浮在右上角空白区域，不改变头部高度。
- 上下文编辑与预览逻辑未改：已有上下文时 `bubble-context-preview` 仍展示在描述下方并可点击编辑；上下文图标仍可通过悬浮气泡后点击打开。
- 只读场景（`editable=false` 且 `contextEditable` 或 `editable` 为假）不显示 `.bubble-tools`，有上下文时在头部显示 `上下文` 标签，与改动前一致。
