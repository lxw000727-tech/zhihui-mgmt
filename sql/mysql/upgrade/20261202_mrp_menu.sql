-- 5b MRP 菜单落库（主审授权，仅此一项授权变更）
-- 已于 2026-12-02 02:10 在本地库执行；本文件为可重放留档（INSERT IGNORE，固定 id）。
-- 菜单为全局配置（system_menu 无 tenant_id）；仅授租户 1 超级管理员角色 role_id=1。
-- 父级：1162 生产制造（type=1, parent_id=0）；路径相对段 mrp/run、mrp/suggestion。
START TRANSACTION;
INSERT IGNORE INTO system_menu (id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,updater) VALUES
(13535,'MRP运算','',2,6,1162,'mrp/run','','erp/mrp/run/index','ErpMrpRun',0,b'1',b'1',b'1','longtask','longtask'),
(13536,'MRP建议','',2,7,1162,'mrp/suggestion','','erp/mrp/suggestion/index','ErpMrpSuggestion',0,b'1',b'1',b'1','longtask','longtask'),
(13537,'MRP运算查询','erp:mrp:query',3,1,13535,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','longtask','longtask'),
(13538,'MRP运算执行','erp:mrp:generate',3,2,13535,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','longtask','longtask'),
(13539,'MRP建议查询','erp:mrp:query',3,1,13536,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','longtask','longtask'),
(13540,'MRP建议改量','erp:mrp:update',3,2,13536,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','longtask','longtask'),
(13541,'MRP建议转单','erp:mrp:convert',3,3,13536,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','longtask','longtask');
INSERT IGNORE INTO system_role_menu (id,role_id,menu_id,creator,updater,tenant_id) VALUES
(31559,1,13535,'longtask','longtask',1),
(31560,1,13536,'longtask','longtask',1),
(31561,1,13537,'longtask','longtask',1),
(31562,1,13538,'longtask','longtask',1),
(31563,1,13539,'longtask','longtask',1),
(31564,1,13540,'longtask','longtask',1),
(31565,1,13541,'longtask','longtask',1);
COMMIT;
