package cn.iocoder.yudao.module.erp.dal.dataobject.mrp;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;

/**
 * ERP MRP 建议 DO
 *
 * 一条建议对应「一个物料在本次运算中的净需求」：
 * 有 BOM 的物料出工单建议，无 BOM 的物料出请购建议；
 * grossCount / stockAvailable / transitCount / netCount 为计算快照，
 * suggestCount 默认等于净需求、允许人工调整。
 *
 * @author 智慧管理平台
 */
@TableName("erp_mrp_suggestion")
@KeySequence("erp_mrp_suggestion_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ErpMrpSuggestionDO extends BaseDO {

    /**
     * 编号
     */
    @TableId
    private Long id;
    /**
     * 所属运算批次编号
     *
     * 关联 {@link ErpMrpRunDO#getId()}
     */
    private Long runId;
    /**
     * 建议类型
     *
     * 枚举 {@link cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpSuggestionTypeEnum}
     */
    private Integer suggestionType;
    /**
     * ERP 产品编号
     *
     * 关联 {@link cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO#getId()}
     * 物料在 ERP 侧无对应产品时为空
     */
    private Long productId;
    /**
     * 物料编码（与 erp_product.bar_code / mes_md_item.code 对齐）
     */
    private String itemCode;
    /**
     * 毛需求（计算快照）
     */
    private BigDecimal grossCount;
    /**
     * 可用量（库存 - 预留，计算快照）
     */
    private BigDecimal stockAvailable;
    /**
     * 采购在途（计算快照）
     */
    private BigDecimal transitCount;
    /**
     * 净需求（计算快照）
     */
    private BigDecimal netCount;
    /**
     * 建议量，默认等于净需求，可人工调整
     */
    private BigDecimal suggestCount;
    /**
     * 需求来源订单号（逗号分隔）
     */
    private String sourceOrderNos;
    /**
     * 状态
     *
     * 枚举 {@link cn.iocoder.yudao.module.erp.enums.mrp.ErpMrpSuggestionStatusEnum}
     */
    private Integer status;
    /**
     * 转出的正式单号（采购订单号 / 生产工单号）
     */
    private String bizNo;

}
