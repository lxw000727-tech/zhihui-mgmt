-- L168：到货通知单新增「部分收货」字典值（值 6，现有 0/2/3/4 未使用）
-- 幂等：重复执行不会插入重复行
INSERT INTO system_dict_data
    (sort, label, value, dict_type, status, color_type, css_class, remark,
     creator, create_time, updater, update_time, deleted)
SELECT 3, '部分收货', '6', 'mes_wm_arrival_notice_status', 0, '', '',
       'L168 MES 到货通知分批收货中间态', '1', NOW(), '1', NOW(), 0
FROM DUAL
WHERE NOT EXISTS (
    SELECT 1 FROM system_dict_data
    WHERE dict_type = 'mes_wm_arrival_notice_status' AND value = '6' AND deleted = 0
);
