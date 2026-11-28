package cn.iocoder.yudao.module.erp.api.mes;

import java.math.BigDecimal;
import java.util.Map;

/**
 * ERP 销售退货 → MES 退货实收汇总 Provider
 *
 * 模块依赖方向为 mes → erp：接口定义在 ERP，由 MES 模块实现（Spring Bean 注入）
 * 用途：退货退款（afterSaleType=1）的应退上限按 MES 实收 + 质检汇总计算
 *
 * @author 拓普定制
 */
public interface ErpSaleReturnReceivedCapProvider {

    /**
     * 按物料编码汇总指定 ERP 退货单号下 MES 退货的"实收合格数量"
     *
     * 口径（拓普）：
     * 1. 数量取 mes_wm_return_sales_detail 实收明细合计（按批次入库的数量）
     * 2. 行上 rqc_check_flag = true（需要质检）时，质检未合格（quality_status != 1 合格）的行不计入
     * 3. 已取消（CANCELED）的 MES 退货单不计入
     *
     * @param erpReturnNo ERP 销售退货单号（XSTH）
     * @return key = MES 物料编码（与 erp_product.bar_code 对齐），value = 实收合格数量合计
     */
    Map<String, BigDecimal> getReceivedQualifiedQuantityMap(String erpReturnNo);

}
