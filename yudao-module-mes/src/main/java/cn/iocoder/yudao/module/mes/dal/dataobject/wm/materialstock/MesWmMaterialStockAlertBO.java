package cn.iocoder.yudao.module.mes.dal.dataobject.wm.materialstock;

import lombok.Data;

import java.math.BigDecimal;

/**
 * MES 库存安全库存预警聚合结果
 *
 * 来源：mes_md_item（min_stock 安全库存 / safe_stock_flag 启用标记）
 *      + mes_wm_material_stock（按物料汇总 quantity）
 */
@Data
public class MesWmMaterialStockAlertBO {

    /** 物料编号 */
    private Long itemId;
    /** 物料编码 */
    private String itemCode;
    /** 物料名称 */
    private String itemName;
    /** 现存量（库存台账 quantity 汇总） */
    private BigDecimal stockQuantity;
    /** 安全库存（mes_md_item.min_stock） */
    private BigDecimal safetyStock;
    /** 缺口（安全库存 - 现存量，仅低于安全库存时有值） */
    private BigDecimal shortage;

}