package cn.iocoder.yudao.module.erp.dal.dataobject.sale;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

/** 售后/索赔记录。 */
@TableName("erp_sale_after_sale")
@KeySequence("erp_sale_after_sale_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpSaleAfterSaleDO extends BaseDO {
    @TableId
    private Long id;
    private Long orderId;
    private String orderNo;
    private Long customerId;
    private String customerName;
    private Integer type;
    private String description;
    private Integer status;
    private String result;
    private String relatedNo;
}
