package cn.iocoder.yudao.module.erp.dal.dataobject.mrp;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.time.LocalDateTime;

/**
 * ERP MRP 运算批次 DO
 *
 * 一次 MRP 运算生成一个批次（单号 MRP 前缀），批次下挂建议行 {@link ErpMrpSuggestionDO}
 *
 * @author 智慧管理平台
 */
@TableName("erp_mrp_run")
@KeySequence("erp_mrp_run_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpMrpRunDO extends BaseDO {

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 运算单号，MRP 前缀
     */
    private String no;
    /**
     * 状态
     *
     * 枚举 {@link cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpRunStatusEnum}
     */
    private Integer status;
    /**
     * 需求范围快照（本次参与运算的销售订单号列表，逗号分隔）
     */
    private String demandScope;
    /**
     * 运算时间
     */
    private LocalDateTime runTime;
    /**
     * 备注
     */
    private String remark;

}
