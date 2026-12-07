package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;

/**
 * ERP 销售发运单明细 DO（平台定制）
 *
 * 一行对应一条出库单行（out_item_id）；同一 out_item_id 在全部未取消发运单中的
 * count 合计不得超过出库单行数量（数量守恒，建单事务内复查，超量整单拒绝）
 *
 * @author 智慧管理平台
 */
@TableName(value = "erp_sale_shipment_items")
@KeySequence("erp_sale_shipment_items_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpSaleShipmentItemDO extends BaseDO {

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 发运单编号
     *
     * 关联 {@link ErpSaleShipmentDO#getId()}
     */
    private Long shipmentId;
    /**
     * 销售出库单行编号（数量守恒按此聚合）
     *
     * 关联 {@link ErpSaleOutItemDO#getId()}
     */
    private Long outItemId;
    /**
     * 销售订单行编号（冗余）
     */
    private Long orderItemId;
    /**
     * 产品编号（冗余）
     */
    private Long productId;
    /**
     * 产品单位编号（冗余）
     */
    private Long productUnitId;
    /**
     * 仓库编号（取自出库明细行）
     */
    private Long warehouseId;
    /**
     * 本次发运数量
     */
    private BigDecimal count;
    /**
     * 已签收数量
     */
    private BigDecimal signedCount;
    /**
     * 拒收/少货数量（签收完成时 signed_count + rejected_count 必须 = count）
     */
    private BigDecimal rejectedCount;
    /**
     * 备注（差额强制归类时写明少货/拒收原因）
     */
    private String remark;

}
