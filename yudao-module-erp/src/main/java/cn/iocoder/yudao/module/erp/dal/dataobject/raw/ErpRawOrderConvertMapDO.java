package cn.iocoder.yudao.module.erp.dal.dataobject.raw;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * ERP 原始订单转换映射 DO（幂等 + 反向映射回退余量）
 *
 * converted_count 为正表示正向转换、为负表示系统单作废/减量生成的反向回退；
 * 幂等键 (tenant_id, idempotency_key) 唯一索引兜底重复提交。
 *
 * @author 智慧管理平台
 */
@TableName("erp_raw_order_convert_map")
@KeySequence("erp_raw_order_convert_map_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpRawOrderConvertMapDO extends BaseDO {

    @TableId
    private Long id;
    /** 原始行编号 */
    private Long rawItemId;
    /** 生成的销售订单编号 */
    private Long saleOrderId;
    /** 生成的销售订单行编号 */
    private Long saleOrderItemId;
    /** 本次转换数量（反向为负） */
    private BigDecimal convertedCount;
    /** 转换时间 */
    private LocalDateTime convertTime;
    /** 转换人 */
    private Long convertUserId;
    /** 幂等键 */
    private String idempotencyKey;

}