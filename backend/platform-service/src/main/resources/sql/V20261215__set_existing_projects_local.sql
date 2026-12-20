-- 存量项目的执行方式统一改为本地执行机（与变更前的行为一致）
-- 背景：V20261214.4 只把配置了项目级执行机地址的项目回填为 LOCAL，其余项目变成了 PLATFORM；
--       但升级前没有配置项目级地址的项目，是依靠用户个人的执行机地址执行的，升级后不应改为平台节点。
-- 规则：本脚本执行时已存在的项目全部改为 LOCAL；列的默认值仍为 PLATFORM，之后新建的项目默认走平台节点。
-- 幂等：重复执行结果不变。
UPDATE `projects`
SET `execution_mode` = 'LOCAL'
WHERE `execution_mode` IS NULL OR `execution_mode` <> 'LOCAL';
