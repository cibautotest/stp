-- 报告生命周期重构后：同一批次会创建多条用例报告（reports.type='SINGLE'），
-- 原 (batch_id, type) 唯一索引会导致计划/批量执行第二条用例报告插入失败；
-- 合并报告（BATCH）的唯一性改由预创建 + 收尾更新保证，这里改为普通索引。
ALTER TABLE `reports`
  DROP INDEX `uk_reports_batch_type`,
  ADD KEY `idx_reports_batch_type` (`batch_id`, `type`);
