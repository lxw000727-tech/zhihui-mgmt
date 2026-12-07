package cn.iocoder.yudao.module.erp.service.sale.bo;

import lombok.Data;
import lombok.experimental.Accessors;

import java.math.BigDecimal;

/**
 * 退货单退款额度汇总 BO（L119：销售退货列表 VO 的 cap 口径字段）
 *
 * 三个金额与 {@code GET /erp/sale-return/refund-finish-preview} 同一口径、同一份公式：
 * 已退款 = 退货单 refundPrice；应退上限 = calculateCapAmount；剩余应退 = 上限 − 占用额（下限 0）
 *
 * @author 智慧管理平台
 */
@Data
@Accessors(chain = true)
public class ErpSaleRefundCapSummaryBO {

    /** 已退款金额，单位：元 */
    private BigDecimal refundedPrice;

    /** 应退上限，单位：元 */
    private BigDecimal capAmount;

    /** 剩余应退，单位：元 */
    private BigDecimal remainingAmount;

}
