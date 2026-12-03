package cn.iocoder.yudao.module.ai.dal.dataobject.sale;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

/**
 * AI 起草销售订单草稿。
 */
@TableName("ai_sale_order_draft")
@KeySequence("ai_sale_order_draft_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiSaleOrderDraftDO extends TenantBaseDO {

    @TableId
    private Long id;
    private Long userId;
    private Long conversationId;
    private String sourceText;
    private String draftJson;
    private Integer aiDraftFlag;
    /** 0 草稿；1 已提交 */
    private Integer status;
    private Long submittedOrderId;
    private String submitDiff;
}