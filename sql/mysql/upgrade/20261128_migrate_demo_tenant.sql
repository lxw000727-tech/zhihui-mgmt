-- ============================================================
-- E2 数据隔离迁移脚本（2026-11-28）
-- 目标：tenant 1 = 真实上线库（业务表清空等待真实数据）
--       tenant 100 = 演示租户（承接全部模拟数据，可完整演示）
-- 前置：全库已备份 backup/ruoyi-vue-pro_20261128_pre_reserved.sql
-- 幂等：仅迁移 tenant_id=1 的业务数据，重复执行无副作用
-- ============================================================

-- 1. 生成并执行业务表迁移（mes_ / erp_ 开头的表：tenant_id 1 → 100）
--    用存储过程逐表 UPDATE，避免手工枚举漏表
DROP PROCEDURE IF EXISTS migrate_demo_data;
DELIMITER //
CREATE PROCEDURE migrate_demo_data()
BEGIN
    DECLARE done INT DEFAULT 0;
    DECLARE t VARCHAR(64);
    DECLARE cur CURSOR FOR
        SELECT TABLE_NAME FROM information_schema.TABLES
        WHERE TABLE_SCHEMA = DATABASE()
          AND (TABLE_NAME LIKE 'mes\_%' OR TABLE_NAME LIKE 'erp\_%')
          AND TABLE_NAME != 'mes_md_auto_code_record';  -- 编码记录保留在 1（计数器连续性，无隔离意义）
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;
    OPEN cur;
    read_loop: LOOP
        FETCH cur INTO t;
        IF done = 1 THEN LEAVE read_loop; END IF;
        SET @sql = CONCAT('UPDATE `', t, '` SET tenant_id = 100 WHERE tenant_id = 1');
        PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
    END LOOP;
    CLOSE cur;
END //
DELIMITER ;
CALL migrate_demo_data();
DROP PROCEDURE IF EXISTS migrate_demo_data;

-- 2. 建演示租户（套餐=普通套餐 111）
INSERT INTO system_tenant (id, name, contact_user_id, contact_name, contact_mobile, status, package_id,
                           expire_time, account_count, creator, create_time, updater, update_time, deleted)
SELECT 100, '演示租户（模拟数据）', NULL, '演示管理员', '', 0, 111, '2099-12-31 00:00:00', 999,
       'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (SELECT 1 FROM system_tenant WHERE id = 100 AND deleted = 0);

-- 3. 复制角色到演示租户（全部角色原样复制，保证权限面一致）
INSERT INTO system_role (name, code, sort, data_scope, data_scope_dept_ids, status, type, remark, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT name, CONCAT(code, '_demo'), sort, data_scope, data_scope_dept_ids, status, type, CONCAT('演示租户: ', IFNULL(remark, '')),
       'admin', NOW(), 'admin', NOW(), 0, 100
FROM system_role WHERE tenant_id = 1 AND deleted = 0
  AND NOT EXISTS (SELECT 1 FROM system_role r2 WHERE r2.tenant_id = 100 AND r2.code = CONCAT(system_role.code, '_demo') AND r2.deleted = 0);

-- 3.1 复制角色-菜单授权（按 code_demo 对应关系）
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT r100.id, rm.menu_id, 'admin', NOW(), 'admin', NOW(), 0, 100
FROM system_role_menu rm
JOIN system_role r1 ON r1.id = rm.role_id AND r1.tenant_id = 1 AND r1.deleted = 0
JOIN system_role r100 ON r100.code = CONCAT(r1.code, '_demo') AND r100.tenant_id = 100 AND r100.deleted = 0
WHERE rm.tenant_id = 1 AND rm.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM system_role_menu rm2
      WHERE rm2.role_id = r100.id AND rm2.menu_id = rm.menu_id AND rm2.tenant_id = 100 AND rm2.deleted = 0);

-- 4. 建演示管理员（密码与超管一致：123456，复用其 bcrypt 哈希）
INSERT INTO system_users (id, username, password, nickname, remark, dept_id, post_ids, status, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT 9000, 'demo', (SELECT password FROM system_users WHERE id = 1 AND tenant_id = 1),
       '演示管理员', '演示租户管理员', NULL, NULL, 0, 'admin', NOW(), 'admin', NOW(), 0, 100
WHERE NOT EXISTS (SELECT 1 FROM system_users WHERE username = 'demo' AND tenant_id = 100 AND deleted = 0);

-- 4.1 绑定 demo 用户 → super_admin_demo 角色
INSERT INTO system_user_role (user_id, role_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT 9000, r.id, 'admin', NOW(), 'admin', NOW(), 0, 100
FROM system_role r WHERE r.tenant_id = 100 AND r.code = 'super_admin_demo' AND r.deleted = 0
  AND NOT EXISTS (SELECT 1 FROM system_user_role ur WHERE ur.user_id = 9000 AND ur.role_id = r.id AND ur.tenant_id = 100 AND ur.deleted = 0);
