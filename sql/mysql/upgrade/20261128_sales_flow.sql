-- ============================================================
-- 拓普销售业务流转改造 升级脚本（2026-11-28）
-- 配套改动：发货通知单审核环节 + 通知单→出库单贯通 + ERP订单→工单桥接
-- 说明：
--  1) 发货通知单状态机扩展：草稿(0)→待审核(2)→待出库(3)→已完成(4)，
--     已完成(4) 字典已存在无需重建；本次补 2=待审核
--  2) 工单来源类型补 3=ERP销售订单（桥接下推使用）
--  3) 新增按钮权限 mes:wm-sales-notice:approve，授权给现有持有
--     通知单权限的全部角色（保持授权面不变原则）
--  4) 历史数据：既有"待出库(3)"通知单视为历史已审核，不回补审核流程
-- 幂等性：均为条件插入，可重复执行
-- ============================================================

-- 1. 字典：发货通知单状态补 待审核(2)
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT 4, '待审核', '2', 'mes_wm_sales_notice_status', 0, 'warning', '', '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (
    SELECT 1 FROM system_dict_data
    WHERE dict_type = 'mes_wm_sales_notice_status' AND value = '2' AND deleted = 0
);

-- 2. 字典：工单来源类型补 ERP销售订单(3)
INSERT INTO system_dict_data (sort, label, value, dict_type, status, color_type, css_class, remark, creator, create_time, updater, update_time, deleted)
SELECT 3, 'ERP销售订单', '3', 'mes_pro_work_order_source_type', 0, 'primary', '', '', 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (
    SELECT 1 FROM system_dict_data
    WHERE dict_type = 'mes_pro_work_order_source_type' AND value = '3' AND deleted = 0
);

-- 3. 菜单：发货通知单下新增"审核发货通知"按钮权限（parent=1255）
INSERT INTO system_menu (name, permission, type, sort, parent_id, path, icon, component, component_name,
                         status, visible, keep_alive, always_show, creator, create_time, updater, update_time, deleted)
SELECT '审核发货通知', 'mes:wm-sales-notice:approve', 3, 6, 1255, '', '', NULL, NULL,
       0, 1, 1, 1, 'admin', NOW(), 'admin', NOW(), 0
WHERE NOT EXISTS (
    SELECT 1 FROM system_menu
    WHERE permission = 'mes:wm-sales-notice:approve' AND deleted = 0
);

-- 4. 授权：将新按钮授权给所有已持有通知单更新权限的角色
INSERT INTO system_role_menu (role_id, menu_id, creator, create_time, updater, update_time, deleted, tenant_id)
SELECT rm.role_id,
       (SELECT id FROM system_menu WHERE permission = 'mes:wm-sales-notice:approve' AND deleted = 0 LIMIT 1),
       'admin', NOW(), 'admin', NOW(), 0, rm.tenant_id
FROM system_role_menu rm
WHERE rm.menu_id = 1258          -- mes:wm-sales-notice:update
  AND rm.deleted = 0
  AND NOT EXISTS (
      SELECT 1 FROM system_role_menu rm2
      JOIN system_menu m2 ON m2.id = rm2.menu_id
      WHERE rm2.role_id = rm.role_id
        AND m2.permission = 'mes:wm-sales-notice:approve'
        AND rm2.deleted = 0
  );
