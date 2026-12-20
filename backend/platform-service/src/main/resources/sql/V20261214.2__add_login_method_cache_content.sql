-- 登录缓存内容由平台持有：执行时随请求下发给执行端，登录成功后由执行端回传（纳管节点上容器是全新的，没有本地缓存文件）
ALTER TABLE `login_methods`
  ADD COLUMN `cache_content` LONGTEXT NULL COMMENT '登录缓存内容（Midscene 缓存 YAML，login_{id}.cache.yaml 的内容）' AFTER `cache_status`;
