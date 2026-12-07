package cn.iocoder.yudao.module.erp.api.mes;

import cn.iocoder.yudao.module.erp.api.mes.dto.ErpProductBomComponentDTO;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ERP MRP → MES BOM Provider
 *
 * 模块依赖方向为 mes → erp：接口定义在 ERP，由 MES 模块实现（Spring Bean 注入）。
 * 用途：MRP 归集出毛需求后，按 BOM 递归展开到子件，需要读取 MES 的 BOM 主数据。
 * 口径：BOM 表 mes_md_product_bom（itemId=父件、bomItemId=子件、quantity=单件用量），
 * 父件与子件均以物料编码（mes_md_item.code）标识，编码与 erp_product.bar_code 对齐。
 *
 * @author 智慧管理平台
 */
public interface ErpProductBomProvider {

    /**
     * 批量查询 BOM 子件（仅启用状态的 BOM）
     *
     * 查询次数与父件数量无关：物料一次 IN 查询、BOM 一次 IN 查询、子件物料一次 IN 查询。
     *
     * @param parentItemCodes 父件物料编码集合
     * @return key = 父件物料编码，value = 子件列表；无 BOM 的父件不出现在结果中
     */
    Map<String, List<ErpProductBomComponentDTO>> getBomComponentMap(Collection<String> parentItemCodes);

    /**
     * 判断物料编码在 MES 主数据中是否存在（用于 MRP 报「订单产品未映射」而非静默跳过）
     *
     * @param itemCodes 物料编码集合
     * @return 已存在的物料编码集合
     */
    Set<String> getExistingItemCodes(Collection<String> itemCodes);

}
