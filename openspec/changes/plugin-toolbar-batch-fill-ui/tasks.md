# Tasks: plugin-toolbar-batch-fill-ui

## 1. 工具栏

- [x] 1. 工具栏改为两行：第一行标题 / 用户 / 登出，第二行批量填写数据 / 清空 / 导出步骤
- [x] 2. 三个操作按钮统一尺寸、圆角，配线性图标；补充深色模式样式
- [x] 3. 删除随机数按钮、弹窗、样式与脚本

## 2. 批量填写数据弹窗

- [x] 4. 入口改名「批量填写数据」，按钮说明与导出弹窗文案同步
- [x] 5. 标题、数据分组、字段名的说明改为问号提示；重要说明改为顶部提示条
- [x] 6. 数据分组加宽，与「读取本页表单」「添加字段」同一行
- [x] 7. 字段表增加间距、分隔线与表头底色；窄视口改为两行卡片
- [x] 8. 删除「应用 JSON」，保存时自动应用 JSON；JSON 有误时拦截保存

## 3. 深度定位

- [x] 9. 导出弹窗「Midscene 深度定位」默认勾选
- [x] 10. playground 菜单「Deep Locate」默认开启（构建产物唯一字符串替换 + 语法校验）

## 4. 验证

- [x] 11. `scripts/export-test-case.js`、`static/js/index.ac5049b9.js` 语法校验
- [x] 12. 插件端到端（`verification/e2e-plugin.cjs`）
- [x] 13. 整理平台与插件深度定位的排查记录

## 5. 启动脚本遗留项

- [x] 14. `start-platform.bat` 超时提示里的日志路径改为实际位置 `backend\platform-service\logs\platform-service.log`（仅改路径文本，未重新触发超时分支验证）
