-- 阶段二第 2 部分：发运通知菜单 + 权限（可重跑、幂等）
-- 红线：只操作 tenant_id = 1，绝不触碰其它租户（含 100）。
-- 权限串：erp:shipment-notify:query（列表/未读数）、erp:shipment-notify:update（标记已读）

-- 1) 菜单：挂在「销售业务」(13521) 下，排在「发运单」(sort=5) 之后
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name,
                         status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
SELECT '发运通知', 'erp:shipment-notify:query', 2, 6, 13521, 'shipment-notify', 'ep:message',
       'erp/sale/shipment-notify/index', 'ErpShipmentNotify', 0, b'1', b'1', b'0',
       'system', NOW(), 'system', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM system_menu WHERE permission = 'erp:shipment-notify:query'
                                 AND type = 2 AND deleted = 0) t);

SET @notify_menu_id = (SELECT id FROM system_menu
                       WHERE permission = 'erp:shipment-notify:query' AND type = 2 AND deleted = 0 LIMIT 1);

-- 2) 按钮权限：标记已读
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name,
                         status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
SELECT '发运通知标记已读', 'erp:shipment-notify:update', 3, 1, @notify_menu_id, '', '', '', '',
       0, b'1', b'1', b'1', 'system', NOW(), 'system', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM system_menu WHERE permission = 'erp:shipment-notify:update'
                                 AND type = 3 AND deleted = 0) t);

SET @notify_btn_id = (SELECT id FROM system_menu
                      WHERE permission = 'erp:shipment-notify:update' AND type = 3 AND deleted = 0 LIMIT 1);

-- 3) 授权：super_admin / gm / sale_manager / sale_staff / ship_staff（**仅 tenant_id = 1**）
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, m.id, 'system', NOW(), 'system', NOW(), b'0', 1
FROM system_role r
JOIN system_menu m ON m.id IN (@notify_menu_id, @notify_btn_id) AND m.deleted = 0
WHERE r.tenant_id = 1 AND r.deleted = 0 AND r.status = 0
  AND r.code IN ('super_admin', 'gm', 'sale_manager', 'sale_staff', 'ship_staff')
  AND NOT EXISTS (SELECT 1 FROM (SELECT role_id, menu_id FROM system_role_menu WHERE deleted = 0) rm
                  WHERE rm.role_id = r.id AND rm.menu_id = m.id);

-- 4) 核对输出
SELECT @notify_menu_id AS menu_id, @notify_btn_id AS button_id;
SELECT r.id AS role_id, r.code, COUNT(rm.id) AS granted
FROM system_role r LEFT JOIN system_role_menu rm ON rm.role_id = r.id AND rm.menu_id IN (@notify_menu_id, @notify_btn_id) AND rm.deleted = 0
WHERE r.tenant_id = 1 AND r.code IN ('super_admin', 'gm', 'sale_manager', 'sale_staff', 'ship_staff') AND r.deleted = 0
GROUP BY r.id, r.code ORDER BY r.id;