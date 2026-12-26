# 设计说明

## 回传结果细分
- `uploadCacheFile` 返回值由 `'uploaded' | 'missing'` 扩展为 `'uploaded' | 'missing' | 'failed'`：请求非 2xx 或网络异常返回 `'failed'`（仍只告警不抛出），供调用方判断能否清理本地文件。
- `login-cache.ts` 的 `uploadLoginCacheIfChanged` 返回值同步补 `'failed'`。

## 本地缓存清理
- `cache-upload.ts` 新增 `removeCacheFileIfExists(file)`：`unlink` 成功返回 `true`；文件不存在按已清理处理；其它错误只告警不抛出。
- `Worker.uploadCacheIfPresent` 返回是否上传成功；成功时调用 `removeLocalCacheFile(caseId, cacheKey)` 删除 `midscene_run/cache/{cacheIdFor(caseId, cacheKey)}.cache.yaml`。
- 成功路径：缓存上传后先生成录制脚本（`CodeRecorder` 需读取本地缓存 YAML），**录制结束后**再删除本地缓存文件；失败路径：上传成功后立即删除。

## 范围说明
- 仅清理用例缓存文件；登录缓存文件（`login_{id}.cache.yaml`，分片时为 `login_{id}__env_{id}.cache.yaml`）不在本次清理范围（分片登录缓存平台不保存，删除会丢失缓存）。
- 删除失败不影响执行结果，仅告警。
