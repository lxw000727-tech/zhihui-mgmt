package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpAccountDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * ERP 销售退货 DO
 *
 * @author 智慧管理平台
 */
@TableName(value = "erp_sale_return")
@KeySequence("erp_sale_return_seq") // 用于 Oracle、PostgreSQL、Kingbase、DB2、H2 数据库的主键自增。如果是 MySQL 等数据库，可不写。
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpSaleReturnDO extends BaseDO {

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 销售退货单号
     */
    private String no;
    /**
     * 退货状态
     *
     * 枚举 {@link cn.iocoder.yudao.module.erp.enums.ErpAuditStatus}
     */
    private Integer status;
    /**
     * 客户编号
     *
     * 关联 {@link ErpCustomerDO#getId()}
     */
    private Long customerId;
    /**
     * 结算账户编号
     *
     * 关联 {@link ErpAccountDO#getId()}
     */
    private Long accountId;
    /**
     * 销售员编号
     *
     * 关联 AdminUserDO 的 id 字段
     */
    private Long saleUserId;
    /**
     * 退货时间
     */
    private LocalDateTime returnTime;

    /**
     * 销售订单编号
     *
     * 关联 {@link ErpSaleOrderDO#getId()}
     */
    private Long orderId;
    /**
     * 销售订单号
     *
     * 冗余 {@link ErpSaleOrderDO#getNo()}
     */
    private String orderNo;

    /**
     * 合计数量
     */
    private BigDecimal totalCount;
    /**
     * 最终合计价格，单位：元
     *
     * totalPrice = totalProductPrice + totalTaxPrice - discountPrice + otherPrice
     */
    private BigDecimal totalPrice;
    /**
     * 已退款金额，单位：元
     *
     * 目的：和 {@link cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceReceiptDO} 结合，记录已退款金额
     */
    private BigDecimal refundPrice;

    /**
     * 售后类型：1退货退款、2仅退款
     *
     * 创建时确定；goodsFinished/refundFinished/closed 只许服务层回写，不走 SaveReqVO
     */
    private Integer afterSaleType;
    /**
     * 货物环节完成标记：MES 退货收货上架完成后回写（仅退款类型创建时即置 1）
     */
    private Boolean goodsFinished;
    /**
     * 退款环节完成标记：累计退款达到应退上限后由退款服务回写
     */
    private Boolean refundFinished;
    /**
     * 售后是否关闭（关闭需 goods_finished=1 且 refund_finished=1）
     */
    private Boolean closed;
    /**
     * 售后关闭时间
     */
    private LocalDateTime closedTime;

    // ========== L75 退款收口留痕：人工确认退款完成（累计口径保留，仅加人工收口） ==========

    /**
     * 人工确认退款完成的操作人编号（关联 AdminUserDO 的 id）
     *
     * 累计退款达上限的自动置位不写本列（为 null），据此区分自动/人工两种置位来源
     */
    private Long refundConfirmUserId;
    /**
     * 人工确认退款完成的时间
     */
    private LocalDateTime refundConfirmTime;
    /**
     * 人工确认退款完成的备注说明（≤200 字）
     */
    private String refundConfirmRemark;

    /**
     * 合计产品价格，单位：元
     */
    private BigDecimal totalProductPrice;
    /**
     * 合计税额，单位：元
     */
    private BigDecimal totalTaxPrice;
    /**
     * 优惠率，百分比
     */
    private BigDecimal discountPercent;
    /**
     * 优惠金额，单位：元
     *
     * discountPrice = (totalProductPrice + totalTaxPrice) * discountPercent
     */
    private BigDecimal discountPrice;
    /**
     * 其它金额，单位：元
     */
    private BigDecimal otherPrice;

    /**
     * 附件地址
     */
    private String fileUrl;
    /**
     * 备注
     */
    private String remark;

}