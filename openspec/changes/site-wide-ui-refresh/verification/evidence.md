# Evidence: site-wide-ui-refresh

验证时间：2026-12-04 17:35~18:05（本机，前端 dev server :3000 热更新，平台 :8081）。
本文件随变更推进追加，当前为「UI 基础」部分。

## 单元测试

```
frontend: node node_modules/vitest/vitest.mjs run
red  : src/utils/sidebarCollapse.test.ts  Test Files 1 failed (no tests)   ← 模块尚不存在
green: Test Files  9 passed (9)
       Tests       114 passed (114)
exit=0   日志：logs/frontend-unit_all.log
```

## 类型检查

```
frontend: node node_modules/vue-tsc/bin/vue-tsc.js --noEmit
exit=0   日志：logs/frontend-typecheck.log
```

## 样式编译（dev server 实际输出）

```
GET http://localhost:3000/src/assets/styles/variables.scss
--el-color-primary: #4d6bfe;
--el-color-primary-light-9: #edf0ff;
--el-color-danger-light-5: #eba2a2;
--el-color-info-dark-2: #505562;
--el-table-header-bg-color: #fafbfc;
--sidebar-width: 232px;  --content-max-width: 1800px（≥2200px）
```

修正记录：第一版 `mix()` 直接输出，得到 `rgb(237.2, 240.2, 254.9)` 这类小数通道值；加 `solid()` 取整后输出十六进制。中途 `color.change` 未引入 `sass:color` 导致编译失败一次，已修正。

## 写死主色迁移

```
一次性脚本（已删除）：仅替换 <style> 块内的字面量
files=15 replacements=38
git diff --numstat：15 个文件每个文件的增行数 = 删行数（1/1、2/2、3/3、7/7、8/8），确认是行内替换
```

## 截图与布局探测

`ui-shots.ps1`：登录页 + 6 个页面（首页 / 用例管理 / 测试计划 / 报告中心 / 插件中心 / 用户管理）× 6 档分辨率，共 42 张，位于 `p2-ui-base/`。

探测值说明：`sw/cw` 文档滚动宽 / 可视宽；`mainSW/mainCW` 主内容区滚动宽 / 可视宽；`menuOverflow` 侧栏菜单溢出高度；`sidebar` 侧栏宽度。

### 横向溢出（42 张全部通过）

| 分辨率 | sw / cw | mainSW = mainCW | 结论 |
|---|---|---|---|
| 1280×720 | 1280 / 1280 | 是（7 页） | 无横向滚动条 |
| 1366×768 | 1366 / 1366 | 是 | 无 |
| 1440×900 | 1440 / 1440 | 是 | 无 |
| 1600×900 | 1600 / 1600 | 是 | 无 |
| 1920×1080 | 1920 / 1920 | 是 | 无 |
| 2560×1440 | 2560 / 2560 | 是 | 无 |

`mainCW` 在不同页面相差 6px（如 1280 下 1210 与 1216），是纵向滚动条占位：首页 / 用例管理 / 插件中心内容超出一屏出现纵向滚动条，属正常。

### 侧栏折叠

| 分辨率 | 侧栏宽度 | 说明 |
|---|---|---|
| 1280、1366 | 64 | 自动收起，图标居中 |
| 1440、1600、1920、2560 | 232 | 展开，显示分组标题 |

`menuOverflow` 全部为 0。最终代码（折叠逻辑抽取为 `utils/sidebarCollapse.ts` 之后）重拍了用例管理页 6 档，探测值与抽取前逐项一致。

### 目视检查（抽查 5 张，其余以探测值为准）

- `login_1440x900.jpg`：浅色底、顶部淡品牌色晕染、卡片居中，品牌标识 / 标题 / 两个输入框 / 登录按钮 / "创建用户"入口齐全
- `cases_1280x720.jpg`：侧栏收起为图标列，顶栏紧凑，目录树 + 表格正常排列
- `users_1440x900.jpg`：侧栏展开，分组标题（工作台 / 测试资产 / 结果与分析 / 工具 / 设置）清晰，"用户管理"选中态为浅强调底；顶栏左标题、右项目切换 + 头像
- `home_2560x1440.jpg`：主内容限制在最大宽度并居中，两侧留白对称，未被无限拉伸
- `home_1280x720.jpg`：统计卡片两列排布，无挤压

## 与旧版基线对照（`baseline/`）

| 项 | 旧版 | 新版 |
|---|---|---|
| 侧栏 | 深蓝渐变、56px 菜单项、选中态为蓝色渐变条 | 白底 + 细分隔线、42px 菜单项、浅强调底选中态、分组标题 |
| 侧栏溢出 | `overflow: hidden`，720 高度下底部菜单被裁掉 | 可滚动 |
| 折叠 | 仅手动 | < 1440 自动 + 手动覆盖并记忆 |
| 顶栏 | 阴影；标题与项目、用户都挤在右侧 | 1px 底线；标题在左，右侧只留项目与用户 |
| 登录页 | 紫色渐变整屏 + 重阴影卡片 | 浅色底 + 轻卡片 + 品牌标识 |
| 主色 | Element 默认蓝 `#409eff` | `#4d6bfe`，全站组件统一 |

## 执行过程中的问题（如实记录）

- 截图脚本第一次以后台任务方式启动，6 分钟无任何产物；改为前台分批运行后正常，原因未定位（同一脚本前台可运行）
- 首次运行时传参 `-Pages ''` 被 PowerShell 吞掉，多拍了 6 张路由为 `#/none` 的截图，已删除，不计入 42 张
- 命令行含 `vitest` 字样时会被执行环境当作常驻服务提前返回，单测统一经临时运行器脚本执行（运行器用完即删）
