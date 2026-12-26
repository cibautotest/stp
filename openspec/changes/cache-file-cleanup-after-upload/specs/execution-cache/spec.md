# 执行缓存文件清理

## ADDED Requirements

### Requirement: 缓存上传成功后清理执行机本地缓存文件
执行引擎在每次执行结束回传用例缓存文件成功后 SHALL 删除执行机本地对应的缓存文件（`midscene_run/cache/{cacheIdFor(caseId, cacheKey)}.cache.yaml`）；上传失败或本地文件不存在时不得删除/不得报错抛出，且不影响执行结果。

#### Scenario: 上传成功后删除
- WHEN 执行结束且缓存 PUT 平台返回 2xx
- THEN 本地 `{caseId}[__{cacheKey}].cache.yaml` 被删除，下次执行需使用平台下发的缓存内容。

#### Scenario: 上传失败保留
- WHEN 缓存 PUT 平台返回非 2xx 或请求异常
- THEN 本地缓存文件保留，仅记录告警。

#### Scenario: 录制脚本先读取缓存
- WHEN NLP/YAML 模式执行成功并需要生成录制脚本
- THEN 脚本生成在本地缓存文件删除之前完成。

### Requirement: 登录缓存文件不在清理范围
登录阶段上传的登录缓存文件（`login_*.cache.yaml`）SHALL 保持现有行为不做删除（分片登录缓存平台不保存，删除会导致缓存丢失）。
