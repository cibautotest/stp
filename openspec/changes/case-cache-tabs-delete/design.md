# 设计说明

## 后端接口（兼容现有 `/caches` 查询）
- `DELETE /api/platform/cases/{id}/cache`：清空 `test_cases.cache_content`（单一基础缓存）。
- `DELETE /api/platform/cases/{id}/caches/{cacheKey}`：删除 `case_caches` 单个分片；cacheKey 校验 `[A-Za-z0-9_-]{1,64}`。
- `DELETE /api/platform/cases/{id}/caches`：清空 `cache_content` + 删除该用例所有分片。
- 用例不存在返回 404；删除不存在的缓存幂等返回成功。
- `cache_content` 置空必须用 `UpdateWrapper.set(..., null)`（MyBatis-Plus `updateById` 忽略 null）。

## 前端
- `buildCacheCodeView(content)` / `tokenizeYamlLine(line)`：将缓存 YAML 转为逐行语法着色 token；按缩进识别父子关系生成折叠区间，`- type:` 节点首行提取 `prompt` 作为折叠摘要；同时收集 `type: locate` 节点，按 prompt 为 `locate:` 引用行标注 `locateRef`（匹配序号、xpaths、cache YAML）；未匹配标记 `matched: false`。
- `CacheDialog.vue`：页签式展示，每个页签内容区头部提供「复制内容 / 删除该缓存」，底部提供「删除全部缓存」；删除前 `ElMessageBox.confirm`。
- `CacheContentView.vue`：类似 JSON Viewer 的高亮代码文本视图（行号 + 语法着色 + 行内折叠箭头），点击行首箭头在该行原地收起/展开子行，默认折叠缓存节点，提供全部展开/收起。
- 删除单个页签成功后重新拉取 `/caches`；无剩余缓存则关闭弹窗并提示。
