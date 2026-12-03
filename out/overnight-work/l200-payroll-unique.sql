-- L200：薪酬行按租户 + 月份 + 员工唯一，防止并发生成重复工资行
-- 现状（巡检前）：uk_month_user (month, user_id)，缺少 tenant_id
-- 执行前已核对：无 (tenant_id, month, user_id) 重复数据
ALTER TABLE `hr_payroll`
    DROP INDEX `uk_month_user`,
    ADD UNIQUE KEY `uk_tenant_month_user` (`tenant_id`, `month`, `user_id`);