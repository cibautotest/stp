# Tasks: plugin-export-dialog-env-advanced

## 1. 步骤勾选规则

- [x] 1. 单测（红）：`tests/step-status.test.js` 先于实现运行并失败
- [x] 2. 新增 `scripts/step-status.js`（绿）：单测 8/8 通过
- [x] 3. 打开导出弹窗时按对话区的失败文本纠正步骤状态并写回日志

## 2. 导出弹窗

- [x] 4. 字段顺序调整；定位精度收进「高级」并默认收起
- [x] 5. 灰色说明改为标题旁的问号提示
- [x] 6. 选执行环境后隐藏测试网址与登录方式，校验与请求同步调整
- [x] 7. 「新建执行环境…」：名称、地址、默认登录账户，生成用例时创建
- [x] 8. `auth.js` 新增 `createEnvironment`

## 3. 验证与打包

- [x] 9. 端到端（红 → 绿）：`verification/e2e-plugin.cjs`
- [x] 10. 集成：`verification/integration-api.ps1`（真实后端）
- [x] 11. 回归上一轮的插件端到端 `plugin-toolbar-batch-fill-ui`
- [x] 12. `pack-plugin.ps1` 打包，并用解压后的压缩包重跑端到端
