-- 下一批第一项：发票/原始订单菜单落库（主审授权）
-- 已于 2026-12-02 08:55 在本地库执行；本文件为可重放留档（INSERT IGNORE，固定 id）。
-- 菜单为全局配置（system_menu 无 tenant_id）；仅授租户 1 超级管理员 role_id=1。
-- 父级：679 财务管理、651 销售管理。
START TRANSACTION;
INSERT IGNORE INTO system_menu (id,name,permission,type,sort,parent_id,path,icon,component,component_name,status,visible,keep_alive,always_show,creator,updater) VALUES
(13542,'发票管理','erp:finance-invoice:query',2,3,679,'invoice','','erp/finance/invoice/index','ErpFinanceInvoice',0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13543,'登记发票','erp:finance-invoice:create',3,1,13542,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13544,'作废发票','erp:finance-invoice:update',3,2,13542,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13545,'原始订单','erp:raw-order:query',2,95,651,'raw/order','','erp/raw/order/index','ErpRawOrder',0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13546,'原始订单录入','erp:raw-order:create',3,1,13545,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13547,'原始订单修正','erp:raw-order:update',3,2,13545,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13548,'原始订单转换','erp:raw-order:convert',3,3,13545,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13549,'原始订单关闭','erp:raw-order:close',3,4,13545,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13550,'原始订单重开','erp:raw-order:open',3,5,13545,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','nextbatch','nextbatch'),
(13551,'原始订单作废','erp:raw-order:void',3,6,13545,NULL,NULL,NULL,NULL,0,b'1',b'1',b'1','nextbatch','nextbatch');
INSERT IGNORE INTO system_role_menu (id,role_id,menu_id,creator,updater,tenant_id) VALUES
(31566,1,13542,'nextbatch','nextbatch',1),
(31567,1,13543,'nextbatch','nextbatch',1),
(31568,1,13544,'nextbatch','nextbatch',1),
(31569,1,13545,'nextbatch','nextbatch',1),
(31570,1,13546,'nextbatch','nextbatch',1),
(31571,1,13547,'nextbatch','nextbatch',1),
(31572,1,13548,'nextbatch','nextbatch',1),
(31573,1,13549,'nextbatch','nextbatch',1),
(31574,1,13550,'nextbatch','nextbatch',1),
(31575,1,13551,'nextbatch','nextbatch',1);
COMMIT;
