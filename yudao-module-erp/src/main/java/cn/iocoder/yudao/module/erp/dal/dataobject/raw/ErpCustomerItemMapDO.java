package cn.iocoder.yudao.module.erp.dal.dataobject.raw;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.time.LocalDate;

/**
 * ERP 客户物料对照表 DO（独立多对多主数据）
 *
 * @author 智慧管理平台
 */
@TableName("erp_customer_item_map")
@KeySequence("erp_customer_item_map_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpCustomerItemMapDO extends BaseDO {

    @TableId
    private Long id;
    /** 客户编号 */
    private Long customerId;
    /** 客户料号 */
    private String customerItemCode;
    /** 内部物料编号 */
    private Long productId;
    /** 生效开始日期 */
    private LocalDate effectiveStart;
    /** 生效结束日期（空=长期） */
    private LocalDate effectiveEnd;
    /** 状态：0 启用 1 停用 */
    private Integer status;

}