# 验收用例（代码与单元测试层面）

1. `parseCacheContent` 按 `caches[]` 解析 `yamlWorkflow` 与 `cache.xpaths` 节点；空内容/非结构/非法 YAML 退回原始文本。
   - 位置：`frontend/src/utils/cacheView.test.ts`
2. `buildCacheTabs` 生成基础缓存、`base` 分片、环境分片页签，环境按名称排序，缺失环境名回退 `cacheKey`。
   - 位置：`frontend/src/utils/cacheView.test.ts`
3. `tokenizeYamlLine` 语法着色（key/value/数字/布尔/块标量/注释）；`buildCacheCodeView` 按缩进生成折叠区间并为 `- type:` 节点提取 `prompt` 摘要。
   - 位置：`frontend/src/utils/cacheView.test.ts`
4. `formatCacheSize` KB/MB 格式化。
   - 位置：`frontend/src/utils/cacheView.test.ts`
4.1 `buildCacheCodeView` 将 plan 内 `locate:` 引用匹配顶层 `type: locate` 节点（prompt 精确匹配），带出 nodeIndex/xpaths/cacheYaml；未匹配标记 `matched: false`。
   - 位置：`frontend/src/utils/cacheView.test.ts`
5. `DELETE /cases/{id}/caches/{cacheKey}` 删除单个分片，非法 key 返回 400。
   - 位置：`backend/platform-service/src/test/java/com/smarttesting/platform/controller/TestCaseCacheViewTest.java`
6. `DELETE /cases/{id}/cache` 清空单一基础缓存。
   - 位置：同上
7. `DELETE /cases/{id}/caches` 删除全部缓存（清理基础缓存与所有分片）。
   - 位置：同上
8. 三个删除接口在用例不存在时返回 404。
   - 位置：同上
