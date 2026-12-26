# 验收用例（代码与单元测试层面）

1. `uploadCacheFile` 请求失败（非 2xx / 网络异常）返回 `failed`，不抛出。
   - 位置：`execute-service/test/login-cache.test.ts`（共享的缓存回传函数、平台回传接口不可用）
2. `removeCacheFileIfExists` 文件存在删除成功、不存在返回 `false` 不抛错。
   - 位置：`execute-service/test/login-cache.test.ts`
3. Worker 缓存上传成功后删除本地缓存文件（含分片 `caseId__env_e1.cache.yaml`）。
   - 位置：`execute-service/test/worker-placeholder.test.ts`
4. Worker 缓存上传失败时保留本地缓存文件。
   - 位置：`execute-service/test/worker-placeholder.test.ts`
5. 录制脚本生成先于本地缓存文件删除（录制器执行时缓存文件仍可读）。
   - 位置：`execute-service/test/worker-placeholder.test.ts`
6. 既有登录缓存回传用例与 Worker 占位符用例不回归。
   - 位置：`execute-service/test/login-cache.test.ts`、`execute-service/test/worker-placeholder.test.ts`
