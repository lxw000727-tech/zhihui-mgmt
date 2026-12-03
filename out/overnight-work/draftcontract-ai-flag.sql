-- 草稿契约补全：正式销售订单 AI 来源标记
ALTER TABLE `erp_sale_order`
    ADD COLUMN `ai_draft` BIT(1) NOT NULL DEFAULT b'0' COMMENT '是否 AI 起草生成的正式单';

-- 历史回填：已提交草稿关联的正式单（幂等）
UPDATE `erp_sale_order` o
JOIN `ai_sale_order_draft` d ON d.submitted_order_id = o.id
SET o.ai_draft = b'1'
WHERE d.status = 1 AND d.deleted = 0 AND o.deleted = 0;
-- 回滚：ALTER TABLE `erp_sale_order` DROP COLUMN `ai_draft`;
