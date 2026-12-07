package cn.iocoder.yudao.module.erp.dal.dataobject.finance;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * ERP 财务发票 DO
 *
 * 蓝字票：销项关联销售出库、进项关联采购入库；
 * 红字票：必须关联原蓝字票与一张退款成功的退款单（refund_id）。
 *
 * @author 智慧管理平台
 */
@TableName("erp_finance_invoice")
@KeySequence("erp_finance_invoice_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpFinanceInvoiceDO extends BaseDO {

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 发票类型
     *
     * 枚举 {@link cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceTypeEnum}
     */
    private Integer invoiceType;
    /**
     * 发票号码（同租户唯一）
     */
    private String invoiceNo;
    /**
     * 发票代码
     */
    private String invoiceCode;
    /**
     * 开票日期
     */
    private LocalDate issueDate;
    /**
     * 业务类型
     *
     * 枚举 {@link cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceBizTypeEnum}
     */
    private Integer bizType;
    /**
     * 业务单据编号（销售出库 / 采购入库）
     */
    private Long bizId;
    /**
     * 业务单据号
     */
    private String bizNo;
    /**
     * 订单编号
     */
    private Long orderId;
    /**
     * 订单号
     */
    private String orderNo;
    /**
     * 往来单位编号：销项=客户编号、进项=供应商编号
     */
    private Long partyId;
    /**
     * 往来单位名称
     */
    private String partyName;
    /**
     * 不含税金额
     */
    private BigDecimal amountWithoutTax;
    /**
     * 税额
     */
    private BigDecimal taxAmount;
    /**
     * 价税合计（服务端校验 = 不含税 + 税额，容差 0.01）
     */
    private BigDecimal totalAmount;
    /**
     * 是否红字：0 蓝字、1 红字
     */
    private Integer isRed;
    /**
     * 原蓝字发票编号（红字必填）
     */
    private Long originalInvoiceId;
    /**
     * 退款单编号（红字必填）
     */
    private Long refundId;
    /**
     * 退款单号
     */
    private String refundNo;
    /**
     * 状态
     *
     * 枚举 {@link cn.iocoder.yudao.module.erp.enums.finance.ErpFinanceInvoiceStatusEnum}
     */
    private Integer status;
    /**
     * 发票附件
     */
    private String fileUrl;
    /**
     * 备注
     */
    private String remark;

}
