package cn.iocoder.yudao.module.erp.dal.dataobject.stock;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * ERP 库存对账差异记录 DO（巡检只写本表，不写任何业务库存表）
 */
@TableName("erp_stock_recon_diff")
@KeySequence("erp_stock_recon_diff_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpStockReconDiffDO extends BaseDO {

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 巡检批次号
     */
    private String batchNo;
    /**
     * 核对类型：STOCK_COUNT 数量对账；RESERVED_COUNT 预占对账
     */
    private String checkType;
    /**
     * 产品编号
     */
    private Long productId;
    /**
     * 仓库编号
     */
    private Long warehouseId;
    /**
     * 台账值：erp_stock.count / erp_stock.reserved_count
     */
    private BigDecimal ledgerValue;
    /**
     * 计算值：库存流水累计 / 未完成出库明细占用
     */
    private BigDecimal calculatedValue;
    /**
     * 差额 = 台账值 - 计算值
     */
    private BigDecimal diffValue;
    /**
     * 巡检时间
     */
    private LocalDateTime checkTime;
    /**
     * 备注
     */
    private String remark;
    /** 处置状态：0 待处理 / 1 已确认 / 2 已忽略 */
    private Integer status;
    private Long handlerId;
    private LocalDateTime handleTime;
    private String handleRemark;

}
