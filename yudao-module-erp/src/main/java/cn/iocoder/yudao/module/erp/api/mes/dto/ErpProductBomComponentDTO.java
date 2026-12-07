package cn.iocoder.yudao.module.erp.api.mes.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * ERP → MES BOM 子件 DTO
 *
 * 由 MES 模块按物料编码返回 BOM 子件与单件用量，供 ERP MRP 递归展开使用。
 *
 * @author 智慧管理平台
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ErpProductBomComponentDTO {

    /**
     * 子件物料编码（mes_md_item.code，与 erp_product.bar_code 对齐）
     */
    private String componentItemCode;
    /**
     * 单件用量（mes_md_product_bom.quantity）
     */
    private BigDecimal quantity;

}
