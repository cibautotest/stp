-- 嵌套 JSON 变量（openspec/changes/nested-variable-paths）
-- variables 由扁平 key-value 升级为嵌套对象：旧扁平对象天然是合法嵌套对象，无需数据迁移。
-- TEXT 上限 65535 字节，utf8mb4 中文 3 字节/字，嵌套后容易超限，故改 LONGTEXT。
ALTER TABLE `environments`
  MODIFY COLUMN `variables` LONGTEXT
  COMMENT '环境变量（嵌套 JSON 对象；叶子保留原类型；引用路径如 贷款[0].主贷人.姓名）';

-- 已废弃字段（列保留以便回滚，代码不再读写）：
--   environments.variable_desc  变量描述（AI 参数化改为依赖变量路径）
--   test_cases.params           用例参数（变量定义统一收敛到环境变量）
