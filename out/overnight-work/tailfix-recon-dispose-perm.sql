-- 收尾步骤1：对账处置独立权限 erp:stock-recon:dispose（挂库存查询菜单 624 下）
-- 幂等可重跑
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`,
                           `component_name`, `status`, `visible`, `keep_alive`, `always_show`,
                           `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '库存对账处置', 'erp:stock-recon:dispose', 3, 9, 624, '', '', '', NULL, 0, b'1', b'1', b'1',
       'system', NOW(), 'system', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'erp:stock-recon:dispose' AND `deleted` = b'0');

INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`)
SELECT r.id, m.id, 'system', NOW(), 'system', NOW(), 0, 1
FROM `system_role` r
JOIN `system_menu` m ON m.`permission` = 'erp:stock-recon:dispose' AND m.`deleted` = b'0'
WHERE r.`tenant_id` = 1 AND r.`deleted` = 0
  AND r.`code` IN ('super_admin', 'gm', 'wh_manager', 'fin_manager')
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm WHERE rm.`tenant_id` = 1 AND rm.`role_id` = r.id AND rm.`menu_id` = m.id);
