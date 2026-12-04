-- 环境变量描述：用户为每个环境变量填写的说明（environments.variable_desc，JSON 对象：变量名 → 描述），仅用于展示
ALTER TABLE `environments`
  ADD COLUMN `variable_desc` VARCHAR(2000) DEFAULT NULL COMMENT '环境变量描述（JSON 对象：变量名→描述）' AFTER `variables`;
