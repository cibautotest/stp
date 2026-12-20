# 验证证据

日期：2026-12-19

## 1. 单元测试

命令：`cd frontend && npx vitest run src/utils/stepBubbles.test.ts`

```text
✓ src/utils/stepBubbles.test.ts (26 tests) 14ms
Test Files  1 passed (1)
Tests       26 passed (26)
```

## 2. 类型检查

命令：`cd frontend && npx vue-tsc --noEmit`

```text
退出码 0，无输出
```

## 3. 静态诊断

`ReadLints` 检查 `frontend/src/components/common/StepBubbles.vue`、`frontend/src/utils/stepBubbles.ts`、`frontend/src/utils/stepBubbles.test.ts`：`No diagnostics found.`

## 4. 详情页端到端（Playwright + 系统 Chrome headless，1440×900）

探测用例初始 NLP 四行：`打开登录页面并等待加载 / 输入用户名和密码 / 点击登录按钮 / 断言首页已打开`。

```text
before: ["打开登录页面并等待加载","输入用户名和密码","点击登录按钮","断言首页已打开"]
during drag: bubble is-optimized is-dragging | bubble is-optimized is-drop-after
after: ["输入用户名和密码","点击登录按钮","打开登录页面并等待加载","断言首页已打开"]
order ok: true
saved nlp: "输入用户名和密码\n点击登录按钮\n打开登录页面并等待加载\n断言首页已打开"
saved order ok: true
toast: [ '保存成功' ]
```

截图检查：左侧拖动手柄图标可见，拖动后气泡顺序与预期一致，无样式错乱。

## 5. 清理

- 探测用例 `2134182539915399169` 已通过 `DELETE /api/platform/cases/{id}` 删除。
- 临时验证脚本、截图（工作区根目录 `tmp-drag-verify.cjs` / `tmp-drag-before.png` / `tmp-drag-after.png`）已全部删除。
- 临时启动的前端 Vite dev server 已停止。
