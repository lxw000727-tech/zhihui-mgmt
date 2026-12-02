-- 授权补授微批（grantfix）：仅租户 1，增量补授，不删除既有授权
-- 1) 补建缺失的按钮菜单：mes:wm-return-vendor:finish
--    控制器使用该权限串，但 system_menu 无对应按钮行，导致任何角色都无法持有
INSERT INTO system_menu
    (name, permission, type, sort, parent_id, path, icon, component, component_name,
     status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
SELECT '供应商退货单完成', 'mes:wm-return-vendor:finish', 3, 7, 1224, NULL, '#', NULL, NULL,
       0, 1, 1, 1, '1', NOW(), '1', NOW(), 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM system_menu
    WHERE permission = 'mes:wm-return-vendor:finish' AND deleted = 0
);

-- 2) 供应商退货：仓管员补授 finish（页面/查询/新增/修改已持有）
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, m.id, '1', NOW(), '1', NOW(), 0, 1
FROM system_role r
JOIN system_menu m ON m.permission = 'mes:wm-return-vendor:finish' AND m.deleted = 0
WHERE r.code = 'wh_staff' AND r.tenant_id = 1 AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM system_role_menu rm
      WHERE rm.role_id = r.id AND rm.menu_id = m.id AND rm.tenant_id = 1 AND rm.deleted = 0
  );

-- 3) 薪酬：补页面/父级与按职责分离的按钮（delete/export 不授任何业务角色）
-- 3.1 父级「人力资源」5100：财务经理、出纳缺少时补齐，否则薪酬页面在菜单树不可达
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, m.id, '1', NOW(), '1', NOW(), 0, 1
FROM system_role r
JOIN system_menu m ON m.id = 5100 AND m.deleted = 0
WHERE r.code IN ('fin_manager', 'fin_cashier') AND r.tenant_id = 1 AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM system_role_menu rm
      WHERE rm.role_id = r.id AND rm.menu_id = m.id AND rm.tenant_id = 1 AND rm.deleted = 0
  );

-- 3.2 页面「薪酬核算」5140：三个人事/财务角色都补
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, m.id, '1', NOW(), '1', NOW(), 0, 1
FROM system_role r
JOIN system_menu m ON m.id = 5140 AND m.deleted = 0
WHERE r.code IN ('hr_staff', 'fin_manager', 'fin_cashier') AND r.tenant_id = 1 AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM system_role_menu rm
      WHERE rm.role_id = r.id AND rm.menu_id = m.id AND rm.tenant_id = 1 AND rm.deleted = 0
  );

-- 3.3 hr_staff：query + create + update
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, m.id, '1', NOW(), '1', NOW(), 0, 1
FROM system_role r
JOIN system_menu m ON m.id IN (5141, 5142, 5143) AND m.deleted = 0
WHERE r.code = 'hr_staff' AND r.tenant_id = 1 AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM system_role_menu rm
      WHERE rm.role_id = r.id AND rm.menu_id = m.id AND rm.tenant_id = 1 AND rm.deleted = 0
  );

-- 3.4 fin_manager：query + review
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, m.id, '1', NOW(), '1', NOW(), 0, 1
FROM system_role r
JOIN system_menu m ON m.id IN (5141, 5144) AND m.deleted = 0
WHERE r.code = 'fin_manager' AND r.tenant_id = 1 AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM system_role_menu rm
      WHERE rm.role_id = r.id AND rm.menu_id = m.id AND rm.tenant_id = 1 AND rm.deleted = 0
  );

-- 3.5 fin_cashier：query + pay
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, m.id, '1', NOW(), '1', NOW(), 0, 1
FROM system_role r
JOIN system_menu m ON m.id IN (5141, 13486) AND m.deleted = 0
WHERE r.code = 'fin_cashier' AND r.tenant_id = 1 AND r.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM system_role_menu rm
      WHERE rm.role_id = r.id AND rm.menu_id = m.id AND rm.tenant_id = 1 AND rm.deleted = 0
  );