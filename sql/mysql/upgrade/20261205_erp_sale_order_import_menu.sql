-- 阶段二第 4 部分：销售订单批量导入菜单 + 权限（幂等，仅 tenant_id = 1）
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name,
                         status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
SELECT '订单批量导入', 'erp:sale-order:import', 2, 7, 13521, 'order-import', 'ep:upload-filled',
       'erp/sale/order-import/index', 'ErpSaleOrderImport', 0, b'1', b'1', b'0',
       'system', NOW(), 'system', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM system_menu WHERE permission = 'erp:sale-order:import'
                                 AND type = 2 AND deleted = 0) t);

SET @import_menu_id = (SELECT id FROM system_menu
                       WHERE permission = 'erp:sale-order:import' AND type = 2 AND deleted = 0 LIMIT 1);

INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, @import_menu_id, 'system', NOW(), 'system', NOW(), b'0', 1
FROM system_role r
WHERE r.tenant_id = 1 AND r.deleted = 0 AND r.status = 0
  AND r.code IN ('super_admin', 'gm', 'sale_manager', 'sale_staff')
  AND EXISTS (SELECT 1 FROM (SELECT id FROM system_menu WHERE id = @import_menu_id AND deleted = 0) m)
  AND NOT EXISTS (SELECT 1 FROM (SELECT role_id, menu_id FROM system_role_menu WHERE deleted = 0) rm
                  WHERE rm.role_id = r.id AND rm.menu_id = @import_menu_id);

SELECT @import_menu_id AS menu_id;
SELECT r.id AS role_id, r.code, COUNT(rm.id) AS granted
FROM system_role r LEFT JOIN system_role_menu rm ON rm.role_id = r.id AND rm.menu_id = @import_menu_id AND rm.deleted = 0
WHERE r.tenant_id = 1 AND r.code IN ('super_admin', 'gm', 'sale_manager', 'sale_staff') AND r.deleted = 0
GROUP BY r.id, r.code ORDER BY r.id;