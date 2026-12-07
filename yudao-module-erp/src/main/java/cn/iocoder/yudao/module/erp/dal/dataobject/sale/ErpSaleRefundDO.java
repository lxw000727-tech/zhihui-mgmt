package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpAccountDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceReceiptDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * ERP 售后退款单 DO
 *
 * 退款执行成功后生成负数冲抵收款单（{@link ErpFinanceReceiptDO}），并回填 receipt_id；
 * 状态推进全部走状态条件更新，防并发重复退款
 *
 * @author 智慧管理平台
 */
@TableName(value = "erp_sale_refund")
@KeySequence("erp_sale_refund_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpSaleRefundDO extends BaseDO {

    /**
     * 退款状态 - 待退款
     */
    public static final int STATUS_WAIT = 0;
    /**
     * 退款状态 - 成功
     */
    public static final int STATUS_SUCCESS = 1;
    /**
     * 退款状态 - 失败可重试
     */
    public static final int STATUS_FAIL_RETRYABLE = 2;
    /**
     * 退款状态 - 取消
     */
    public static final int STATUS_CANCELED = 3;

    /**
     * 红冲标记 - 无需红冲
     */
    public static final int INVOICE_RED_NONE = 0;
    /**
     * 红冲标记 - 待红冲
     */
    public static final int INVOICE_RED_WAITING = 1;
    /**
     * 红冲标记 - 已红冲
     */
    public static final int INVOICE_RED_DONE = 2;

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 退款类型：1 退货退款；2 独立退款
     */
    private Integer refundType;
    /**
     * 独立退款原因（type=2 必填）
     */
    private String reason;
    /**
     * 关联售后记录编号（仅引用，不联动状态）
     */
    private Long afterSaleId;
    /**
     * 退款单号
     */
    private String no;
    /**
     * 销售退货单编号
     *
     * 关联 {@link ErpSaleReturnDO#getId()}
     */
    private Long returnId;
    /**
     * 销售退货单号
     *
     * 冗余 {@link ErpSaleReturnDO#getNo()}
     */
    private String returnNo;
    /**
     * 销售订单编号
     *
     * 冗余 {@link ErpSaleReturnDO#getOrderId()}
     */
    private Long orderId;
    /**
     * 销售订单号
     *
     * 冗余 {@link ErpSaleReturnDO#getOrderNo()}
     */
    private String orderNo;
    /**
     * 客户编号
     *
     * 冗余 {@link ErpSaleReturnDO#getCustomerId()}
     */
    private Long customerId;
    /**
     * 结算账户编号（退款账户）
     *
     * 关联 {@link ErpAccountDO#getId()}
     */
    private Long accountId;
    /**
     * 退款金额，单位：元（正数）
     */
    private BigDecimal refundPrice;
    /**
     * 退款状态：0待退款、1成功、2失败可重试、3取消
     */
    private Integer status;
    /**
     * 失败原因（status=2 时记录）
     */
    private String failReason;
    /**
     * 冲抵收款单编号（退款成功后回填）
     *
     * 关联 {@link ErpFinanceReceiptDO#getId()}
     */
    private Long receiptId;
    /**
     * 退款成功时间
     */
    private LocalDateTime refundTime;
    /**
     * 红冲标记：0无需红冲、1待红冲、2已红冲
     *
     * 本期只置标记，不生成红字发票
     */
    private Integer invoiceRedFlag;
    /**
     * 备注
     */
    private String remark;

}
