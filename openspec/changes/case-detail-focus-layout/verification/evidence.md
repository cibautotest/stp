# Evidence: case-detail-focus-layout

## 静态检查与构建

| 检查 | 命令 | 结果 |
|---|---|---|
| 类型检查 | `cd frontend && npx vue-tsc --noEmit` | Exit 0，无输出 |
| 单元测试 | `cd frontend && npx vitest run` | Exit 0，31 个测试文件 / 318 条测试全部通过（含新增 `detailLayout.test.ts` 7 条） |
| 生产构建 | `cd frontend && npm run build` | Exit 0，`vite v5.4.21` 转换 2435 个模块，产出 `dist/`（仅 Sass 既有弃用警告与 chunk 体积提示） |
| IDE 诊断 | ReadLints：改动 7 个文件 | 无 error / warning |

## Playwright 实测

- 主流程脚本（临时文件已删除）执行结果：`SUMMARY {"passed":30,"failed":0}`，详见 `playwright-log.json`。
- 生成脚本自动展开脚本（临时文件已删除）执行结果：`SUMMARY {"passed":3,"failed":0}`，详见 `playwright-generate-log.json`。
- 生成脚本场景使用 `page.route` 模拟 SSE 响应，仅验证前端「确认回写 → 自动展开 → 切 YAML」交互；未消耗真实大模型调用。
- 探测用例 `2135043420102561793` 验收后已通过 `DELETE /api/platform/cases/2135043420102561793` 删除；临时 QA 脚本与错误截图已清理。

## 验证期间发现并修复的问题

- `CaseVariablesEditor` 在列表视图下隐藏挂载的 `JsonVariableEditor` 于 `onMounted` 触发首次 `update:parsed` → `emitTree()`，导致抽屉打开即被误判未保存。已在 `onJsonParsed` / `onJsonError` 中限定仅 JSON 视图处理；P15 验证初始为已保存态、保存按钮禁用。

## 截图

见 `shots/` 下 10 张截图（清单见 `verification/test-cases.md`）。

## 样式调整复验

- 收起按钮：`getComputedStyle` 为 `background rgb(77, 107, 254)`、`color rgb(255, 255, 255)`、宽 24px（实心品牌蓝 + 白箭头）。
- 保存按钮：修改测试地址后仅渲染 `.dirty-dot`（背景 `rgb(214, 69, 69)`），按钮文本为「保存」，无 `is-dirty` 类与「未保存」文字；截图 `02` / `06` 已刷新。
