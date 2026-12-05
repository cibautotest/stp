# Design: ai-optimize-adoption

## 1. 详情页气泡与文本的同步

```
             ┌─ watch(steps, deep) ──► nlpText = stepsToNlp(steps) ─┐
 steps（气泡）│                                                        │ nlpText（文本，保存 / 执行 / AI 优化的输入）
             └─ watch(nlpText) ◄── steps = stepsFromText(nlpText, steps) ┘
```

- `nlpText` 一直是唯一事实源：保存、执行、替换预览、AI 优化输入都读它，原有流程一行没改
- 气泡只在 `stepsVisible` 时参与同步；一个 `syncing` 标志（`nextTick` 后复位）防止同一轮更新里互相回写导致气泡对象被反复重建（会丢焦点、丢参数候选状态）
- 程序性写入（加载用例、切换到气泡、应用优化结果）期间置 `syncing = true`，避免加载时把已存文本的空行"规范化"成脏状态
- `stepsFromText`：文本每行一个气泡；指令与现有气泡相同的行沿用操作类型，其余不标（`method = ''`）；`批量填写：` 行按格式识别为 `formFill`

## 2. "按用户修改后的内容优化"

详情页「AI 优化」按钮把 `nlpText` 传给弹窗，而 `nlpText` 已由气泡实时合成 —— 用户在气泡上的任何修改自动成为下一次优化的输入，不需要额外逻辑。

弹窗 `apply` 事件从 `{ nlp }` 扩展为 `{ nlp, steps, optimizeId, candidates }`：
- `steps`：带操作类型的气泡，详情页直接展示
- `candidates`：推测参数的候选，详情页也能点击切换
- `optimizeId`：用于上报采纳

## 3. 操作类型的会话记录（`utils/caseStepsStorage.ts`）

操作类型只存在于优化结果里，用例落库的是一步一行文本。

| 时机 | 动作 |
|---|---|
| 创建页创建成功 | `saveCaseSteps(caseId, steps)` |
| 详情页气泡变化 | `saveCaseSteps(caseId, steps)` |
| 详情页加载 | `loadCaseSteps(caseId, nlp)`：存的步骤与文本逐行一致才用，否则返回 null |

存储用 `sessionStorage`：关浏览器即失效，不会留下与用例不一致的陈旧数据；文本在别处被改过时自动判定不可信。

## 4. 采纳率

### 记录时机

```
优化成功返回 ──► 后端登记 status=shown, ai_step_count, original_nlp ──► 返回 optimizeId
前端应用     ──► POST /nlp/{optimizeId}/adoption {action: apply, caseId, finalNlp}
              后端：adopted_step_count = countAdopted(original_nlp, finalNlp)
前端放弃     ──► POST /nlp/{optimizeId}/adoption {action: discard}
```

| 场景 | 上报 |
|---|---|
| 详情页：弹窗点「应用」 | apply（应用即采纳，即使用户之后又在气泡上继续改） |
| 创建页：创建成功 | apply，带新用例 id |
| 弹窗关闭未应用 / 弹窗关闭后结果才返回 | discard |
| 创建页：撤销优化 / 再次优化覆盖上一批 | discard |
| 离开页面未处置 | 保持 shown（计入优化次数，不计入应用次数） |

### 为什么后端算采纳步骤数

前端只上报最终文本，比对逻辑只有一份（`NlpOptimizeStatsService.countAdopted`）：逐行 trim 后按多重集合对应，同一行出现多次按次数算。改过的行文本不同 → 不算；删掉的行找不到 → 不算；新增的行不在 original 里 → 不影响。

### 统计口径

- `stepAdoptionRate` = Σ adopted_step_count / Σ ai_step_count（仅 applied 记录）
- `applyRate` = applied / shown+applied+discarded
- 没有数据时比率为 `null`，前端显示 `--`
- 聚合在 Java 里做（数据量小），按 `created_at >= 今天 0 点 - (window-1)` 取窗口；近 7 日逐日返回

### 登记失败不影响优化

`recordShown` 捕获异常返回 null，前端对空 `optimizeId` 不上报；上报接口失败静默（`skipErrorToast` + `catch`）。

## 5. 侧边栏分组（`utils/sidebarGroups.ts`）

- 菜单从模板里的硬编码 13 项改为 `SIDEBAR_GROUPS` 配置（仍是手写登记，不由路由表生成），模板按分组 `v-for`
- 纯函数：`readStoredOpenGroups`（存储坏了 / 没存过 → null）、`toggleOpenGroup`、`autoOpenForPath`、`visibleSidebarItems`
- 侧边栏整体收起时没有分组标题可点 → 所有菜单项显示
- 新增页面仍需在 `SIDEBAR_GROUPS` 和 `router` 两处登记（与原来在 `MainLayout.vue` 和 `router` 两处登记一致）
