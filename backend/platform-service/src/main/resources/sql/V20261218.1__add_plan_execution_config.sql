-- 测试计划执行配置：JSON 对象，字段与用例执行配置一致（dispatchMode/loginMethodId/executionMode/headless/deepLocate/replanningCycleLimit/params）
-- 计划有配置时覆盖计划内用例自己的执行配置；无配置时沿用各用例自身配置
ALTER TABLE `test_plans`
  ADD COLUMN `execution_config` LONGTEXT NULL COMMENT '计划执行配置 JSON（覆盖用例执行配置）' AFTER `description`;
