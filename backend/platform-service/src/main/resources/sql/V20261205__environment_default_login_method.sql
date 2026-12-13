-- 环境默认登录账户：环境可指定一个默认登录账户（login_methods.id，须属于同一项目）
-- 用例执行时的登录账户解析顺序：用例直绑账户(test_cases.login_method_id) > 所属环境默认账户 > 无登录
-- 可重复执行：列已存在时的 1060 可安全跳过
ALTER TABLE `environments`
  ADD COLUMN `default_login_method_id` VARCHAR(64) DEFAULT NULL COMMENT '默认登录账户ID(login_methods.id)' AFTER `base_url`;
