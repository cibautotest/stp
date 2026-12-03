# 验证证据

## 1. Lint（read_lints）

命令：`read_lints(paths = ["frontend/src/views/plans/index.vue", "frontend/src/views/schedule-tasks/index.vue"])`

结果：`totalCount: 0`（无 error / warning）。

## 2. 类型检查

命令：`cd frontend; npx vue-tsc --noEmit 2>&1 | Select-String -Pattern "plans\\index|schedule-tasks"`

结果：无输出（两个文件均无类型报错）。

## 3. 后端接口契约核对

| 接口 | 代码位置 | 观察 |
|---|---|---|
| `GET /api/platform/plans?projectId=` | `backend/.../controller/TestPlanController.java:51-65` | `projectId` 非空 → `testPlanService.listByProject(projectId, userId, role)` |
| `GET /api/platform/schedule-tasks?projectId=` | `backend/.../controller/ScheduledTaskController.java:46-60` | `projectId` 非空 → `scheduledTaskService.listByProject(projectId, userId, role)` |

结论：前端传 `projectId` 即可获得服务端项目过滤，无需改后端。

## 4. 改动文件

```
frontend/src/views/plans/index.vue
frontend/src/views/schedule-tasks/index.vue
openspec/changes/plan-schedule-project-scope/**（本次纳管产物）
```

## 5. 未执行项（如实说明）

- **浏览器端 E2E 点检未执行**：检查时仅 8080（网关）/8081（platform）在监听，3000 前端 dev server 未启动，且没有可用的登录会话，无法完成「切换顶部项目 → 两页列表跟随」的人工/自动化点检。
- 前端改动未构建 dist、未部署到 10.3.71.x，需按「部署清单」重新构建前端后执行 `test-cases.md` 中 E1–E3。
