-- 用例执行配置：记录用例级执行参数（执行方式/登录账户/执行模式/有头无头/深度定位/重规划次数/参数覆盖），JSON 对象
ALTER TABLE `test_cases`
  ADD COLUMN `execution_config` LONGTEXT NULL COMMENT '用例执行配置 JSON（dispatchMode/loginMethodId/executionMode/headless/deepLocate/replanningCycleLimit/params）' AFTER `case_variable_sources`;
