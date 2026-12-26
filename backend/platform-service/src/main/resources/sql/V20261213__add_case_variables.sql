-- 用例变量：与环境变量同构的嵌套 JSON 变量表，随用例保存；引用写法 以 case. 开头的路径
ALTER TABLE `test_cases`
  ADD COLUMN `case_variables` LONGTEXT NULL COMMENT '用例变量（嵌套 JSON 对象；叶子为字符串；引用路径如 case.订单.编号）' AFTER `environment_id`,
  ADD COLUMN `case_variable_sources` LONGTEXT NULL COMMENT '用例变量来源 JSON 对象（变量路径 → manual/import），只用于展示' AFTER `case_variables`;
