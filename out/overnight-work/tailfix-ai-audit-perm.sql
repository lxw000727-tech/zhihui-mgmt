-- 收尾步骤4：AI 审计日聚合查询权限（挂 AI 大模型菜单 791 下）
INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`,
                           `component_name`, `status`, `visible`, `keep_alive`, `always_show`,
                           `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT 'AI审计查询', 'ai:audit:query', 3, 9, 791, '', '', '', NULL, 0, b'1', b'1', b'1', 'system', NOW(), 'system', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'ai:audit:query' AND `deleted` = b'0');

INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `create_time`, `updater`, `update_time`, `deleted`, `tenant_id`)
SELECT r.id, m.id, 'system', NOW(), 'system', NOW(), 0, 1
FROM `system_role` r
JOIN `system_menu` m ON m.`permission` = 'ai:audit:query' AND m.`deleted` = b'0'
WHERE r.`tenant_id` = 1 AND r.`deleted` = 0 AND r.`code` = 'super_admin'
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm WHERE rm.tenant_id=1 AND rm.role_id=r.id AND rm.menu_id=m.id);
