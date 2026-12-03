-- L199：文件上行三接口权限串注册 + 租户 1 业务角色授予
-- 执行方式：mysql -h127.0.0.1 -uroot -p ruoyi-vue-pro < out/overnight-work/l199-file-upload-permissions.sql
-- 回滚：
-- DELETE rm FROM system_role_menu rm JOIN system_menu m ON rm.menu_id=m.id
--   WHERE m.permission IN ('infra:file:upload','infra:file:presigned-url','infra:file:create') AND rm.tenant_id=1;
-- DELETE FROM system_menu WHERE permission IN ('infra:file:upload','infra:file:presigned-url','infra:file:create');

START TRANSACTION;

INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`,
                           `component_name`, `status`, `visible`, `keep_alive`, `always_show`,
                           `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '文件上传', 'infra:file:upload', 3, 2, 95, '', '', '', NULL, 0, b'1', b'1', b'1',
       'system', NOW(), 'system', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'infra:file:upload' AND `deleted` = b'0');

INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`,
                           `component_name`, `status`, `visible`, `keep_alive`, `always_show`,
                           `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '文件预签名', 'infra:file:presigned-url', 3, 3, 95, '', '', '', NULL, 0, b'1', b'1', b'1',
       'system', NOW(), 'system', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'infra:file:presigned-url' AND `deleted` = b'0');

INSERT INTO `system_menu` (`name`, `permission`, `type`, `sort`, `parent_id`, `path`, `icon`, `component`,
                           `component_name`, `status`, `visible`, `keep_alive`, `always_show`,
                           `creator`, `create_time`, `updater`, `update_time`, `deleted`)
SELECT '文件登记', 'infra:file:create', 3, 4, 95, '', '', '', NULL, 0, b'1', b'1', b'1',
       'system', NOW(), 'system', NOW(), b'0'
WHERE NOT EXISTS (SELECT 1 FROM `system_menu` WHERE `permission` = 'infra:file:create' AND `deleted` = b'0');

COMMIT;
