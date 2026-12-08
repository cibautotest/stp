-- 环境变量来源：记录每个变量是怎么加进来的（manual 手工 / import 文件导入 / plugin 插件录制），只用于展示
-- 可重复执行：列已存在时的 1060 可安全跳过
ALTER TABLE `environments`
  ADD COLUMN `variable_sources` LONGTEXT COMMENT '变量来源 JSON 对象（变量路径 → manual/import/plugin）' AFTER `variables`;
