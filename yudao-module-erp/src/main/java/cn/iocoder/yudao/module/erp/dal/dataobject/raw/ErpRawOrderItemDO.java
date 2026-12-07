package cn.iocoder.yudao.module.erp.dal.dataobject.raw;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * ERP 原始订单子单 DO（行级追溯 + 转换守恒）
 *
 * @author 智慧管理平台
 */
@TableName("erp_raw_order_item")
@KeySequence("erp_raw_order_item_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpRawOrderItemDO extends BaseDO {

    @TableId
    private Long id;
    /** 原始主单编号 */
    private Long rawOrderId;
    /** 行号 */
    private Integer lineNo;
    /** 客户料号原文 */
    private String customerItemCode;
    /** 匹配的内部物料编号（可改，审计） */
    private Long productId;
    /** 原始数量 */
    private BigDecimal quantity;
    /** 客户参考价（只提示，不作默认成交价） */
    private BigDecimal customerPrice;
    /** 要求交付日期 */
    private LocalDate deliveryDate;
    /** 状态：0 未转 1 部分转 2 全转 3 取消 4 关闭 */
    private Integer status;

}