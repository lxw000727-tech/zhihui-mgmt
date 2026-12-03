-- 收尾步骤2：售后索赔独立权限（挂销售订单菜单 672 下）
-- query/create/update 三条；幂等可重跑
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`,
                           `component_name`, `status`, `visible`, `keep_alive`, `always_show`,
                           `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '售后记录查询', 'erp:sale-after-sale:query', 3, 9, 672, '', '', '', NULL, 0, b'1', b'1', b'1', 'system', NOW(), 'system', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'erp:sale-after-sale:query' AND `deleted` = b'0');
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`,
                           `component_name`, `status`, `visible`, `keep_alive`, `always_show`,
                           `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '售后记录创建', 'erp:sale-after-sale:create', 3, 10, 672, '', '', '', NULL, 0, b'1', b'1', b'1', 'system', NOW(), 'system', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'erp:sale-after-sale:create' AND `deleted` = b'0');
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`,
                           `component_name`, `status`, `visible`, `keep_alive`, `always_show`,
                           `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '售后记录更新', 'erp:sale-after-sale:update', 3, 11, 672, '', '', '', NULL, 0, b'1', b'1', b'1', 'system', NOW(), 'system', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'erp:sale-after-sale:update' AND `deleted` = b'0');

-- query：原持有 erp:sale-order:query 的角色
INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`)
SELECT r.id, m.id, 'system', NOW(), 'system', NOW(), 0, 1
FROM `system_role` r
JOIN `system_menu` m ON m.`permission` = 'erp:sale-after-sale:query' AND m.`deleted` = b'0'
WHERE r.`tenant_id` = 1 AND r.`deleted` = 0
  AND r.`code` IN ('super_admin','gm','gm_assistant','sale_manager','sale_staff','sale_clerk','plan_manager','plan_staff','wh_manager','wh_staff','viewer_audit','viewer_factory')
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm WHERE rm.`tenant_id`=1 AND rm.`role_id`=r.id AND rm.`menu_id`=m.id);

-- create/update：原持有 erp:sale-order:update 的角色
INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`)
SELECT r.id, m.id, 'system', NOW(), 'system', NOW(), 0, 1
FROM `system_role` r
JOIN `system_menu` m ON m.`permission` IN ('erp:sale-after-sale:create','erp:sale-after-sale:update') AND m.`deleted` = b'0'
WHERE r.`tenant_id` = 1 AND r.`deleted` = 0
  AND r.`code` IN ('super_admin','sale_manager','sale_clerk','sale_staff')
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm WHERE rm.`tenant_id`=1 AND rm.`role_id`=r.id AND rm.`menu_id`=m.id);
