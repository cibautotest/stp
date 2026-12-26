# Design: case-detail-sidebar-header

## 页面骨架

```
.detail-page (height: calc(100vh - 100px), 抵消 MainLayout padding, 固定高度)
└── .detail-view (display:flex; height:100%)
    ├── CaseInfoSidebar (280px / 收起 46px，占满高度)
    └── .main-col (flex:1; flex-direction:column; min-width:0)
        ├── CaseMetaBar (顶部两行：名称行 + 操作按钮行)
        └── .workspace (flex:1; 原描述/脚本双栏区域不变)
```

- 弹出层（执行配置、替换预览、工作台、缓存弹窗、用例变量抽屉、执行记录抽屉、登录管理弹窗、生成脚本弹窗）仍挂在 `.detail-page` 下（均为 fixed 覆盖层，不参与 flex 布局）。
- 宽度变化只影响 `.main-col`，原 workspace 内 `desc-pane / script-pane` 的百分比与拖拽比例计算基于 workspace 自身宽度，自动适配。
- `<760px` 时 `.detail-view` 改为纵向排列，侧栏变为顶部全宽块。

## 左侧基础信息侧栏 `CaseInfoSidebar.vue`

- Props：`detail`、`directoryName`、`running`、`reportAvailable`、`collapsed`；事件：`back`、`toggle`、`view-report`。
- 头部：返回按钮、标题「用例信息」、收起/展开按钮（`Fold` / `Expand` 图标）；收起时头部纵向排列图标并显示竖排「用例信息」。
- 内容区：
  - 用例名称：块级展示，2 行截断（`-webkit-line-clamp: 2`），title 展示全名。
  - 目录 / 创建时间 / 更新时间 / 最近执行时间：label + 单行省略值（title 可用），时间格式 `YYYY-MM-DD HH:mm:ss`，空值显示 `-`。
  - 状态：沿用原状态映射（执行中/成功/失败/未执行），状态文字后紧跟眼睛按钮；`reportAvailable` 为假时按钮禁用，点击事件仍走父页 `goReport`（与旧眼睛图标一致）。
- 默认展开由父页 `infoSidebarCollapsed = ref(false)` 控制；不写 localStorage。

## 主区顶部 `CaseMetaBar.vue`

- 第一行 `.title-row`：
  - 复制按钮 `.copy-id-btn`（`CopyDocument` 图标，`navigator.clipboard.writeText(detail.id)`，提示「用例 ID 已复制」）。
  - 用例名称 h1 占据整行剩余宽度，改为 `white-space: normal; overflow-wrap: anywhere` 允许长名称换行完整展示；点击仍进入内联编辑（`el-input`），回车/失焦提交 `rename` 事件。
- 第二行 `.ops-row`（`display:flex; flex-wrap:wrap; gap:6px`）：
  - `登录选项`：label + `el-select`（`login-select`，宽 170px）。
  - `环境选择`：label + `EnvironmentSelect`（宽 128px）。
  - 按钮：`执行配置`、`用例变量`（数量/脏点）、`执行`（执行中显示加载并可出现 `停止`）、`保存`（脏点红点）、`查看测试记录`（`v-if=hasRecentReport`）、`替换预览`、`查看缓存`。
  - 去掉「更多」下拉与旧元信息行（项目、创建时间、状态、登录芯片、用例 ID 均不再出现）。
- 登录下拉：
  - Props：`loginMethodId`（经过校验的直接绑定值，不存在于可选项时回落空串）、`loginOptions: { id, label, cacheStatus }[]`、`loginEmptyLabel`、`loginLoading`。
  - 选项：空值（免登录；若所选环境有默认账户则显示「跟随环境默认（CAS/本地登录 · 账号）」）、各可绑定登录方式（`CAS/本地登录 · 账号[（已禁用）]` + 已缓存/未缓存标签）、末项「登录方式管理…」。
  - 选择普通项 emit `select-login`；在详情页 `selectLoginMethod` 调用 `PUT /api/platform/cases/{id}` 仅提交 `loginMethodId` 并合并返回用例（沿用原登录方式管理弹窗「换绑/解绑立即生效」的语义），失败提示错误。
  - 选择「登录方式管理…」emit `manage-login`，父页调用 `openLoginDialog()` 打开原有管理弹窗（新建/编辑/删除登录方式）。

## 目录与时间

- 新增 `utils/caseDirectory.ts`：`resolveDirectoryPath(directories, directoryId)`，沿 `parentId` 上溯拼接 `" / "`；缺失返回空串，父目录缺失回退已有名称，`parentId` 成环用 `seen` 防死循环。
- `fetchCaseDetail` 并行请求登录方式、环境、用例目录（`Promise.all` + 各自 `catch` 兜底），减少首屏等待；`directoryName` 由 `resolveDirectoryPath` 计算。
- `TestCase` 类型补充 `updatedAt?: string`；`refreshExecutionResult` 同步 `updatedAt`；`handleRename` 合并接口返回的 `updatedAt` 等字段，使侧栏时间及时更新。

## 关键决策

- **仅前端改动**：目录路径通过 `getCaseDirectories` + 客户端拼接；不新增后端接口。
- **登录切换立即保存**：与既有登录管理弹窗的绑定/解绑语义保持一致；管理弹窗入口保留在下拉末项，不丢失新建/编辑/删除能力。
- **不展示项目、不展示用例 ID**：按要求移除以聚焦用例本身；ID 仅保留复制按钮。
- **状态眼睛图标沿用原逻辑**：放在状态后，点击 `goReport` 打开 HTML 报告，无报告时禁用并给出 tooltip。
