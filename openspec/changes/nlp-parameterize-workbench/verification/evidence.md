# 验证证据：nlp-parameterize-workbench

## 1. 后端

**本次后端零改动**（复用 `ParameterizationController` 的 `/propose/local` 与 `/stream`，二者在上一变更 `nlp-optimize-workbench` 中已跑过全量单测）。

```
cd backend
mvn -pl platform-service test
[INFO] Tests run: 320, Failures: 0, Errors: 0, Skipped: 0
MVN_EXIT=0
```

## 2. 前端类型检查 / 单测 / 构建

```
npm run type-check   →  vue-tsc --noEmit，0 错误（TYPECHECK_EXIT=0）
npx vitest run       →  Test Files 24 passed (24) / Tests 261 passed (261)
npm run build        →  ✓ built in 31.00s
read_lints           →  改动文件 0 诊断
```

新增 `src/utils/parameterizeCards.test.ts` 9 条全绿。

## 3. API 实测（新构建实例 :8091，Eureka 注册已关闭）

**阶段一：进入工作台只做精确匹配**

```
POST /api/platform/parameterize/propose/local
LOCAL elapsedMs=3167（含首次请求建连/JIT） env=SIT items=2
  kind=exact text=测试主贷甲 -> 贷款[0].主贷人.姓名 occ=1
  kind=exact text=00000000001 -> 贷款[0].主贷人.手机号码 occ=1
```

**阶段二：点「AI 解析参数化」后的事件流**

```
POST /api/platform/parameterize/stream
events: started, exact, variables, reasoning×N, ai, complete
complete: aiSkipped=（空，模型成功） items=2 newVariables=0
  kind=exact text=测试主贷甲 -> 贷款[0].主贷人.姓名 occ=1
  kind=exact text=00000000001 -> 贷款[0].主贷人.手机号码 occ=1
```

> 该样例文本只有精确匹配可挖（模型没有额外语义建议），因此 AI 解析阶段只重复了 exact 结果；
> 前端在 AI 阶段忽略服务端重推的 `exact`、只以 `complete` 的完整提案为准，勾选状态按取值保留。

## 4. 环境清理

- 验证实例已停止，`:8091` 无监听；
- 启动时带 `EUREKA_CLIENT_REGISTER_WITH_EUREKA=false` / `EUREKA_CLIENT_FETCH_REGISTRY=false`，Eureka 注册表始终只有真实实例 `localhost:platform-service:8081`；
- 临时请求/响应文件已删除。

## 5. 证据缺口

浏览器端三栏交互（C1–C9）未做自动化点验：本机 8080/8081 由 Docker/WSL 承载，需重新构建镜像后人工走一遍。
