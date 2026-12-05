-- 阶段二第 6 部分（ISSUE-108）：知识库部门范围变更权限串（仅超管）
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name,
                         status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
SELECT '知识库部门范围变更', 'ai:knowledge:perm', 3, 10,
       (SELECT parent_id FROM (SELECT parent_id FROM system_menu WHERE permission = 'ai:knowledge:query'
                                AND deleted = 0 LIMIT 1) t),
       '', '', '', '', 0, b'1', b'1', b'1', 'system', NOW(), 'system', NOW(), b'0'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM (SELECT id FROM system_menu WHERE permission = 'ai:knowledge:perm'
                                 AND deleted = 0) t);

SET @perm_btn_id = (SELECT id FROM system_menu WHERE permission = 'ai:knowledge:perm' AND deleted = 0 LIMIT 1);

-- 仅授 super_admin（tenant 1）
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r.id, @perm_btn_id, 'system', NOW(), 'system', NOW(), b'0', 1
FROM system_role r
WHERE r.tenant_id = 1 AND r.deleted = 0 AND r.status = 0 AND r.code = 'super_admin'
  AND NOT EXISTS (SELECT 1 FROM (SELECT role_id, menu_id FROM system_role_menu WHERE deleted = 0) rm
                  WHERE rm.role_id = r.id AND rm.menu_id = @perm_btn_id);

SELECT @perm_btn_id AS button_id;
SELECT r.id AS role_id, r.code, COUNT(rm.id) AS granted
FROM system_role r LEFT JOIN system_role_menu rm ON rm.role_id = r.id AND rm.menu_id = @perm_btn_id AND rm.deleted = 0
WHERE r.tenant_id = 1 AND r.code = 'super_admin' AND r.deleted = 0
GROUP BY r.id, r.code;