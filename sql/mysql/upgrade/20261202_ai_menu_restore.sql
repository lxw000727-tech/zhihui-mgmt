-- AI 管理菜单恢复（主审授权：仅恢复 791/793/794/800 及按钮，仅授租户 1 超管）
-- 已于 2026-12-02 09:42 在本地库执行；本文件为可重放留档。
START TRANSACTION;
UPDATE system_menu SET deleted = 0, updater = 'followup'
WHERE id IN (791,793,794,795,796,797,798,800,801,802,803,804);
INSERT IGNORE INTO system_role_menu (id,role_id,menu_id,creator,updater,tenant_id) VALUES
(31576,1,791,'followup','followup',1),
(31577,1,793,'followup','followup',1),
(31578,1,794,'followup','followup',1),
(31579,1,795,'followup','followup',1),
(31580,1,796,'followup','followup',1),
(31581,1,797,'followup','followup',1),
(31582,1,798,'followup','followup',1),
(31583,1,800,'followup','followup',1),
(31584,1,801,'followup','followup',1),
(31585,1,802,'followup','followup',1),
(31586,1,803,'followup','followup',1),
(31587,1,804,'followup','followup',1);
COMMIT;
