-- ============================================================
-- AI 平台显示名：通义千问 -> 阿里云百炼（2026-12-02）
-- 范围：仅 system_dict_data.label（显示层）
-- 不动：value='TongYi'（ai_api_key.platform / ai_model.platform / DashScope 路由键）
-- 幂等：label 已是「阿里云百炼」时影响 0 行，可重复执行
-- 说明：后端 DictDataServiceImpl 无服务端缓存；管理端刷新页面即可取到新 label
-- ============================================================

UPDATE `system_dict_data`
SET `label` = '阿里云百炼',
    `updater` = '1',
    `update_time` = NOW()
WHERE `dict_type` = 'ai_platform'
  AND `value` = 'TongYi'
  AND `label` <> '阿里云百炼';

SELECT `id`, `label`, `value`, `dict_type`, `status`, `deleted`
FROM `system_dict_data`
WHERE `dict_type` = 'ai_platform'
  AND `value` = 'TongYi';