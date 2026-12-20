-- 报告概览：记录本次执行生效的执行配置快照，供报告概览页签展示
ALTER TABLE `reports`
  ADD COLUMN `execution_config` LONGTEXT NULL COMMENT '本次执行生效的执行配置快照 JSON（dispatchMode/loginMethodId/executionMode/headless/deepLocate/replanningCycleLimit/params/environmentId/executionConcurrency）' AFTER `yaml_flow`;

ALTER TABLE `plan_reports`
  ADD COLUMN `execution_config` LONGTEXT NULL COMMENT '本次计划执行配置快照 JSON（空=沿用各用例自身执行配置）' AFTER `environment_id`;
