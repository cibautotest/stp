# 执行完成后清理执行机本地缓存文件

## 背景
本地执行时，平台删除缓存只清理数据库（`test_cases.cache_content` / `case_caches`），但执行机本地磁盘仍保留 `midscene_run/cache/{cacheId}.cache.yaml`。平台未下发 `cacheContent` 时引擎不删除该文件，Midscene 仍命中本地缓存，且执行结束后 Worker 又把本地文件回传平台，导致已删除的缓存重新生效。

## 目标
执行结束上传缓存文件成功后，删除执行机本地对应的缓存文件（`midscene_run/cache/{caseId}[__{cacheKey}].cache.yaml`），保证平台是缓存唯一真相源；上传失败或文件不存在时保留/忽略，不影响执行结果。

## 影响范围
- 执行引擎：`execute-service/src/core/worker.ts`（上传成功后删除本地缓存；删除放在录制脚本生成之后）、`cache-upload.ts`（回传结果区分失败并新增清理函数）、`login-cache.ts`（返回类型补 `failed`）。
- 后端 / 前端：无改动。
- 执行镜像：**需要重新构建并发布**（改动位于 `execute-service/src/**`，平台节点容器内运行同样生效）。
