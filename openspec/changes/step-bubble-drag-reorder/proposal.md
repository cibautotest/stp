# Proposal: step-bubble-drag-reorder

## Why

测试用例详情页的「测试描述」以步骤气泡展示时，调整步骤顺序只能点击气泡右上角的上移 / 下移按钮，步骤较多时需要多次点击，操作不够直观。用户希望可以直接用鼠标拖动气泡调整步骤顺序。

## What Changes

- 步骤气泡左侧增加拖动手柄（可编辑状态下显示），按住手柄拖动气泡。
- 拖动经过其它气泡时，按鼠标位于该气泡上半区 / 下半区显示放置位置指示线（放到它前面 / 后面）。
- 松开鼠标后按放置位置重排步骤列表，并沿用现有 `v-model` 同步链路写回 NLP 文本与本地草稿。
- 保留原有上移 / 下移按钮，键盘操作与无障碍路径不受影响。
- 新增纯函数 `dropStep` 与对应单元测试。

## Impact

- 前端：`frontend/src/components/common/StepBubbles.vue`、`frontend/src/utils/stepBubbles.ts`、`frontend/src/utils/stepBubbles.test.ts`。
- 组件被详情页、创建页、AI 优化工作台共用；仅当 `editable` 为真时启用拖拽，其它只读场景不受影响。
- 后端、执行引擎、插件均未改动。
- 部署：仅前端 `dist` 需要重新构建；无需重新部署后端、执行引擎或插件。
