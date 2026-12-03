# 验证证据：playwright-code-execution

## 2.10 报告幂等修复（一次执行两份报告 216/217）— 2026-11-23

### 根因确认（DB 实测）

- `reports` 216/217 同 executionId `f80747f4-deca-4bde-acc1-fbd50f6f05a4`，created_at 相差 10s（01:21:29 / 01:21:39）；214/215 同 `a96996d7-...` 相差 3s。第一条来自执行引擎回调（ExecutionCallbackController），第二条来自 10s 定时同步（ExecutionStatusSyncService），两条写入路径均无幂等约束。
- 全库重复对（SINGLE 且 result 相同）共 **52 对**。

### 修复实施

1. `Report.java` 加 `executionId` 字段；SQL `V20261125__add_reports_execution_id.sql`（已确认无 BOM）。
2. 新建 `service/ExecutionReportService.upsertSingleReport`：按 execution_id 查重 → 存在则 `updateById` 原位更新（保留 id/createdAt）→ 否则 insert；统一 `apiExchangeMapper.updateReportIdByExecutionId` 关联。
3. `ExecutionCallbackController`（补 `setType("SINGLE")`）与 `ExecutionStatusSyncService.createSingleReport` 两处写入点收敛至该服务；两文件移除直连 ReportMapper/ApiExchangeMapper。
4. `BatchExecutionService` 的 BATCH 合并报告不受影响（batchId 路径，已确认唯一 BATCH 写入点）。

### 验证证据

| 项 | 结果 |
|---|---|
| `mvn -q -pl platform-service -am compile -DskipTests` | EXIT 0 |
| MySQL 迁移 `V20261125` | `SHOW COLUMNS` 返回 `execution_id varchar(64) YES MUL NULL` |
| 历史数据清理：api_exchange.report_id 迁移至保留行 + execution_id 回填 + 删除重复行 | 重复对查询返回空（0 行）；`SELECT id, execution_id` → 214=`a96996d7-...`、216=`f80747f4-...`；api_exchange 两个 execution 各 7 条均指向 214/216 |
| 运行时幂等验证（P1–P3） | **未验证**：需用户重启 platform-service 后执行一次用例实测 |

### 待用户执行

- 重启 platform-service（本次后端 jar 改动需重新部署生效）。
- 按本目录 test-cases.md「五、报告幂等」P1–P3 实测一次执行，确认只生成一份报告。

## 2.11 录制脚本 selector 全部退化为 xpath — 2026-11-29

### 根因确认（真实登录页复现）

- 现象：录制脚本三步全是 `xpath=/html/body/div[1]/...`（用例 `2091780082940739585`，STP 登录页）。
- 根因 ①（主因）：在 tsx（dev 模式）下直接执行探测函数 → `page.evaluate: ReferenceError: __name is not defined`。esbuild keepNames 给函数体内每个内部函数注入 `__name(...)`，序列化到浏览器后未定义；`probe()` 的空 catch 把异常吞掉，只剩 xpath 兜底。
- 根因 ②：Midscene 1.12.2 Locate 任务实际形态为 `output.element.center: [415,460]`（数组）、`rect: {left:273, top:446, width:282, height:30}`（对象），原代码按 `center.x` / `rect[0]` 取值恒为空，'Plan' 命中（首次执行无缓存）永不探测。

### 修复后探测输出（同一登录页，tsx 环境）

| 步骤 | 修复前 | 修复后 |
|---|---|---|
| 用户名输入框 | 仅 xpath | `role=textbox[name="用户名"]`, `[placeholder="用户名"]`, xpath |
| 密码输入框 | 仅 xpath | `role=textbox[name="密码"]`, `[placeholder="密码"]`, xpath |
| 登录按钮 | 仅 xpath（指向 button 内 span） | `role=button[name="登 录"]`, `text="登 录"`, xpath |

集成验证（真实登录页 + DumpCollector + CodeRecorder.generateScript，模拟 Cache/Plan 两种命中形态，不上传平台）：日志 `upgradedSelectors: 3`；生成的脚本：

```ts
await stp.fill(page, ["role=textbox[name=\"用户名\"]", "[placeholder=\"用户名\"]", "xpath=/html/body/div[1]/…/input[1]"], "用户名输入框", "sysadmin");
await stp.fill(page, ["role=textbox[name=\"密码\"]", "[placeholder=\"密码\"]", "xpath=/html/body/div[1]/…/input[1]"], "密码输入框", "admin123");
await stp.click(page, ["role=button[name=\"登 录\"]", "text=\"登 录\"", "xpath=/html/body/div[1]/…/span[normalize-space()=\"登 录\"]"], "登录按钮");
```

生成的 selector 在真实页面上 `locator.count()` 均为 1，`fill` 实际写入成功（`sysadmin` / `admin123`）。

### 验证证据

| 项 | 结果 |
|---|---|
| Vitest `test/dump-collector.test.ts`（真实 Chrome，覆盖 `__name` 中和 / 坐标解析 / 交互元素上溯 / 滚动坐标补偿） | 9 passed；全量 `npx vitest run` 18 passed |
| `npx tsc --noEmit` | EXIT 0 |
| `npx tsc`（构建 dist） | EXIT 0 |
| `read_lints`（dump-collector.ts、dump-collector.test.ts） | 0 错误 |
| 真实 NLP 执行全链路（`POST :3001/execute/async` → 录制上传 → 详情页脚本） | **未验证**：需调用 AI 模型，本次未触发；待用户重跑一次 NLP 用例后在详情页确认脚本 |
