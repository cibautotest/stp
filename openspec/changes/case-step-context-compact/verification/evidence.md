# Evidence: case-step-context-compact

## 静态检查与构建

| 检查 | 命令 | 结果 |
|---|---|---|
| 类型检查 | `cd frontend && npx vue-tsc --noEmit` | Exit 0，无输出 |
| 单元测试 | `cd frontend && npx vitest run` | Exit 0，32 个文件 / 323 条测试全部通过 |
| 生产构建 | `cd frontend && npx vite build --emptyOutDir=false` | Exit 0，转换 2438 个模块（仅既有 Sass 弃用与 chunk 体积提示） |
| IDE 诊断 | ReadLints：`StepBubbles.vue` | 无 error / warning |

## Playwright 实测输出摘要

```json
{
  "bubble": { "t": 281, "b": 348, "h": 67 },
  "idx": { "t": 282, "b": 304, "h": 22, "w": 22, "txt": "1" },
  "head": null,
  "tools": { "t": 277, "b": 297, "h": 20, "w": 84 },
  "ctxBtn": { "t": 277, "b": 297, "h": 20, "w": 20, "txt": "" },
  "text": { "t": 279, "b": 350, "h": 71, "txt": "在用户名输入框输入sysadmin，在密" }
}
ctxVisible true title 为此步骤添加补充上下文（不作为业务步骤描述）
ctxBox { h: 118, text: '步骤上下文（仅作为该步 AI 提示，不进入步骤描述）0/2000' }
```

- 横向对比改动前同一用例：bubble-body h=89、head h=18（text「添加上下文」）、idx.t=282、text.t=301。
- 临时 Vite dev server 已停止，端口 3000 已释放；未产生探测数据。

## 截图

见 `shots/` 下 3 张截图（清单见 `verification/test-cases.md`）。
