# Evidence: case-detail-sidebar-header

## 静态检查与构建

| 检查 | 命令 | 结果 |
|---|---|---|
| 类型检查 | `cd frontend && npx vue-tsc --noEmit` | Exit 0，无输出 |
| 单元测试 | `cd frontend && npx vitest run` | Exit 0，32 个测试文件 / 323 条测试全部通过（含新增 `caseDirectory.test.ts` 5 条） |
| 生产构建 | `cd frontend && npx vite build --emptyOutDir=false` | Exit 0，转换 2438 个模块，产出 `dist/`（仅既有 Sass 弃用警告与 chunk 体积提示） |
| IDE 诊断 | ReadLints：改动 7 个文件 | 无 error / warning |

## Playwright 实测

- 测试用例：探测用例 `2135216009580093441`（长名称 + 已绑登录方式 + 目录）+ 有报告用例 `2092517138474168322`。
- 结果：`SUMMARY {"passed":20,"failed":0}`，详见 `playwright-log.json`。
- 验证后探测用例已通过 `DELETE /api/platform/cases/2135216009580093441` 删除；临时 QA 脚本已删除；临时 Vite dev server 已停止（端口 3000 释放）。

## 截图

见 `shots/` 下 7 张截图（清单见 `verification/test-cases.md`）。
