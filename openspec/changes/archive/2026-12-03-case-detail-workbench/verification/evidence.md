# 验证证据：case-detail-workbench

执行时间：2026-11-25

## 1. 单元测试（Vitest）

```
cd frontend; npx vitest run
 ✓ src/utils/script-diagnostics.test.ts (9 tests) 21ms
 ✓ src/utils/index.test.ts (9 tests) 30ms
 Test Files  2 passed (2)
      Tests  18 passed (18)
   Duration  1.02s
exitCode = 0
```

## 2. 类型 / 静态检查

IDE 的 `read_lints` 存在缓存陈旧问题（修改后仍报旧行号），以 `vue-tsc --noEmit` 为准：

```
cd frontend; npx vue-tsc --noEmit
退出码 2（项目既有类型错误 58 条，均为改动前已存在）
本次改动文件命中错误数：0
  src/views/detail/index.vue
  src/components/detail/CaseMetaBar.vue
  src/components/detail/ScriptPanel.vue
  src/components/detail/CacheDialog.vue
  src/components/code/CodeViewer.vue
  src/utils/script-diagnostics.ts
```

修复过程中处理的两类真实问题：
1. axios 封装的返回值类型声明为 `AxiosResponse<T>`（运行时已由拦截器解包），新代码统一以 `as unknown as T` 收窄，避免把类型问题扩散到全局封装；
2. `script-diagnostics.ts` 中跨行状态在 `forEach` 回调内赋值，TS 控制流分析将其收窄为 `never`，改为显式 `for` 循环后消除。

## 3. 构建

```
cd frontend; npm run build
✓ built in 36.96s
exitCode = 0
（仅既有 chunk 体积告警，与本次改动无关）
```

## 4. Vite 模块编译（开发态）

dev server（http://localhost:3000）逐个请求被改动模块，均返回 200，说明单文件编译无错误：

```
200  /src/views/detail/index.vue              len=99118
200  /src/components/detail/CaseMetaBar.vue   len=33208
200  /src/components/detail/ScriptPanel.vue   len=38315
200  /src/components/detail/CacheDialog.vue   len=11132
200  /src/components/code/CodeViewer.vue      len=15033
```

## 5. 运行环境状态

| 服务 | 端口 | 状态 |
|---|---|---|
| 后端 platform-service | 8081 | 监听中 |
| 网关 | 8080 | 监听中 |
| 执行引擎 | 3001 | 监听中 |
| 前端 dev | 3000 | 本次启动，HTTP 200 |

## 6. 未完成的验证项

- 手工验收 MT-01 ~ MT-12（见 `test-cases.md`）需要登录态与真实用例数据，本次未执行，交由业务侧在浏览器中确认。
- 执行链路（提交 → 轮询 → 报告）本次未实跑，代码路径与既有 `views/cases` 的轮询一致（3s / 最多 100 次）。
