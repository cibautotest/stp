# 验证证据

- 前端类型检查：`cd frontend && npx vue-tsc --noEmit` → 退出码 0
- 前端单测：`cd frontend && npx vitest run src/utils/cacheView.test.ts` → 1 个测试文件、11 个用例全部通过（含语法着色 token、折叠区间生成、locate 引用匹配与未匹配）
- 后端编译：`mvn -q -pl platform-service -am test-compile` → 退出码 0
- 后端单测：`mvn -q -pl platform-service test -Dtest=TestCaseCacheViewTest` → 退出码 0
- 用户要求仅完成代码与基础单元测试，未做端到端验证与接口实测
