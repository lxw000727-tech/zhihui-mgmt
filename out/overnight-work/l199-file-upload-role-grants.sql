-- L199：租户 1 业务角色授予三个文件上行权限
-- 执行方式：mysql -h127.0.0.1 -uroot -p ruoyi-vue-pro < out/overnight-work/l199-file-upload-role-grants.sql
-- 回滚：DELETE rm FROM system_role_menu rm JOIN system_menu m ON rm.menu_id=m.id WHERE m.permission IN ('infra:file:upload','infra:file:presigned-url','infra:file:create') AND rm.tenant_id=1;

START TRANSACTION;
-- 授予租户 1 全部持有至少一个菜单的角色（无业务菜单角色不授）
INSERT INTO `system_role_menu` (`role_id`, `menu_id`, `creator`, `create_time`, `updater`, `update_time`,
                                `deleted`, `tenant_id`)
SELECT r.id, m.id, 'system', NOW(), 'system', NOW(), 0, 1
FROM `system_role` r
JOIN `system_menu` m ON m.`permission` IN ('infra:file:upload', 'infra:file:presigned-url', 'infra:file:create')
    AND m.`deleted` = b'0'
WHERE r.`tenant_id` = 1 AND r.`deleted` = 0
  AND EXISTS (SELECT 1 FROM `system_role_menu` rm WHERE rm.`tenant_id` = 1 AND rm.`role_id` = r.id AND rm.`deleted` = 0)
  AND NOT EXISTS (SELECT 1 FROM `system_role_menu` rm2 WHERE rm2.`tenant_id` = 1 AND rm2.`role_id` = r.id
                  AND rm2.`menu_id` = m.id);

COMMIT;