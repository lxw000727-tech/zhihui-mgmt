package cn.iocoder.yudao.module.erp.dal.dataobject.stock;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.math.BigDecimal;

/**
 * 预占释放审计 DO（阶段二第 5 部分）：每次释放都留一行，便于对账与追责。
 *
 * @author 智慧管理平台
 */
@TableName("erp_stock_reservation_release")
@KeySequence("erp_stock_reservation_release_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpStockReservationReleaseDO extends BaseDO {

    public static final String REASON_TIMEOUT = "TIMEOUT";
    public static final String REASON_MANUAL = "MANUAL";

    @TableId
    private Long id;

    private Long saleOutId;

    private String saleOutNo;

    private Long orderId;

    private Long productId;

    private Long warehouseId;

    private BigDecimal releaseCount;

    private String reason;

}