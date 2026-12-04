-- 用例级执行环境：每个用例可独立指定测试环境（environments.id），仅对该用例生效；为空 = 不使用环境
ALTER TABLE `test_cases`
  ADD COLUMN `environment_id` VARCHAR(64) DEFAULT NULL COMMENT '用例执行环境ID（environments.id，空=不使用环境）' AFTER `params`;
