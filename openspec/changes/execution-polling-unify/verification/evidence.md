# Evidence: execution-polling-unify

验证时间：2026-12-04 19:00~19:40（本机）。**本机服务当时全部处于关闭状态**（Docker Desktop 未运行，MySQL / Eureka / Platform / Gateway / 执行引擎 / 前端均未监听），因此本次只有单元测试与静态检查的证据，没有端到端证据。

## 红绿记录

```
frontend: node node_modules/vitest/vitest.mjs run src/utils/executionPolling.test.ts

red   : exit=1  Test Files 1 failed (1)  Tests no tests
         Error: Failed to load url ./executionPolling … Does the file exist?        ← 模块尚不存在

green?: exit=0  Tests 12 passed | 2 failed
         × useExecutionPoller > 轮询进行中 polling 为 true；作用域销毁… → expected true to be false
         × useExecutionPoller > stop() 中止当前轮询                       → expected true to be false
         根因：stop() 里把归属凭证置空，run() 的 finally 判断不到自己，polling 永远停在 true

green : exit=0  Test Files 1 passed (1)  Tests 12 passed (12)                     ← 修复后
```

## 类型检查

```
frontend: node node_modules/vue-tsc/bin/vue-tsc.js --noEmit
第一次 exit=2
  src/stores/cases.ts(163,85):        error TS2339: Property 'error' does not exist on type '… | { kind: "aborted"; … }'
  src/views/create/index.vue(653,33): error TS2339: Property 'error' does not exist on type '… | { kind: "aborted"; … }'
  原因：aborted 结果没有 error 字段，分支未收紧
修复（对 aborted 单独分支）后 exit=0
```

## 全量单测

```
frontend: node node_modules/vitest/vitest.mjs run
Test Files  10 passed (10)
Tests       126 passed (126)      ← 上一次提交为 9 文件 114 例
exit=0
```

## 端到端

未执行。原因见文首。环境启动后按 `test-cases.md` 的 E1~E5 补做，结果追加到本文件。
