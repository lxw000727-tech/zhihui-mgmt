package cn.iocoder.yudao.module.ai.dal.mysql.biz;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 小普智询 · 业务数据查询 Mapper
 *
 * 仅包含只读统计/明细查询，供 AI 上下文注入使用。
 * 注意：金额类字段（total_price 等）不在此查询——金额汇总属于敏感口径，由敏感守卫拦截。
 */
@Mapper
public interface AiBizDataQueryMapper {

    // ===== 库存（mes_wm_material_stock + mes_md_item）=====

    @Select("SELECT COUNT(DISTINCT s.item_id) AS 物料种类, ROUND(SUM(s.quantity),1) AS 总数量 " +
            "FROM mes_wm_material_stock s WHERE s.deleted = 0")
    List<Map<String, Object>> stockSummary();

    @Select("SELECT i.name AS 物料名称, i.code AS 物料编码, ROUND(SUM(s.quantity),1) AS 库存数量, COUNT(*) AS 批次数 " +
            "FROM mes_wm_material_stock s LEFT JOIN mes_md_item i ON i.id = s.item_id " +
            "WHERE s.deleted = 0 GROUP BY s.item_id, i.name, i.code ORDER BY SUM(s.quantity) DESC LIMIT 15")
    List<Map<String, Object>> stockTopItems();

    // ===== 生产工单（mes_pro_work_order）=====

    @Select("SELECT status, COUNT(*) AS cnt FROM mes_pro_work_order WHERE deleted = 0 GROUP BY status")
    List<Map<String, Object>> workOrderCountByStatus();

    @Select("SELECT code AS 工单号, name AS 工单名称, quantity AS 计划数量, quantity_produced AS 已产出数量, status " +
            "FROM mes_pro_work_order WHERE deleted = 0 ORDER BY id DESC LIMIT 10")
    List<Map<String, Object>> workOrderRecent();

    // ===== 质量检验（mes_qc_iqc）=====

    @Select("SELECT COUNT(*) AS 检验单总数, ROUND(SUM(check_quantity),1) AS 检验总数, " +
            "ROUND(SUM(qualified_quantity),1) AS 合格数, ROUND(SUM(unqualified_quantity),1) AS 不良数 " +
            "FROM mes_qc_iqc WHERE deleted = 0")
    List<Map<String, Object>> iqcSummary();

    @Select("SELECT code AS 检验单号, check_quantity AS 检验数, qualified_quantity AS 合格数, " +
            "unqualified_quantity AS 不良数, check_result AS 判定, status " +
            "FROM mes_qc_iqc WHERE deleted = 0 ORDER BY id DESC LIMIT 10")
    List<Map<String, Object>> iqcRecent();

    // ===== 采购订单（erp_purchase_order，不含金额）=====

    @Select("SELECT status, COUNT(*) AS cnt FROM erp_purchase_order WHERE deleted = 0 GROUP BY status")
    List<Map<String, Object>> purchaseCountByStatus();

    @Select("SELECT o.no AS 采购单号, IFNULL(sp.name,'-') AS 供应商, o.total_count AS 商品数量, o.status " +
            "FROM erp_purchase_order o LEFT JOIN erp_supplier sp ON sp.id = o.supplier_id " +
            "WHERE o.deleted = 0 ORDER BY o.id DESC LIMIT 10")
    List<Map<String, Object>> purchaseRecent();

    // ===== 销售订单（erp_sale_order，不含金额）=====

    @Select("SELECT status, COUNT(*) AS cnt FROM erp_sale_order WHERE deleted = 0 GROUP BY status")
    List<Map<String, Object>> saleCountByStatus();

    @Select("SELECT o.no AS 销售单号, IFNULL(c.name,'-') AS 客户, o.total_count AS 商品数量, o.status " +
            "FROM erp_sale_order o LEFT JOIN erp_customer c ON c.id = o.customer_id " +
            "WHERE o.deleted = 0 ORDER BY o.id DESC LIMIT 10")
    List<Map<String, Object>> saleRecent();

    // ===== 销售出库 / 退货 / 退款 / 发票（只读明细，不含金额）=====

    @Select("SELECT o.no AS 出库单号, IFNULL(c.name,'-') AS 客户, o.total_count AS 商品数量, " +
            "o.status AS 状态, o.sign_status AS 签收状态 " +
            "FROM erp_sale_out o LEFT JOIN erp_customer c ON c.id = o.customer_id " +
            "WHERE o.deleted = 0 ORDER BY o.id DESC LIMIT 10")
    List<Map<String, Object>> saleOutRecent();

    @Select("SELECT r.no AS 退货单号, IFNULL(c.name,'-') AS 客户, r.total_count AS 商品数量, " +
            "r.status AS 状态, r.closed AS 已关闭 " +
            "FROM erp_sale_return r LEFT JOIN erp_customer c ON c.id = r.customer_id " +
            "WHERE r.deleted = 0 ORDER BY r.id DESC LIMIT 10")
    List<Map<String, Object>> saleReturnRecent();

    @Select("SELECT f.no AS 退款单号, f.return_no AS 退货单号, f.status AS 状态, f.refund_time AS 退款时间 " +
            "FROM erp_sale_refund f WHERE f.deleted = 0 ORDER BY f.id DESC LIMIT 10")
    List<Map<String, Object>> saleRefundRecent();

    @Select("SELECT i.invoice_no AS 发票号码, i.biz_no AS 单据号, i.status AS 状态, i.issue_date AS 开票日期 " +
            "FROM erp_finance_invoice i WHERE i.deleted = 0 ORDER BY i.id DESC LIMIT 10")
    List<Map<String, Object>> saleInvoiceRecent();

    // ===== 设备（mes_dv_machinery / mes_dv_repair）=====

    @Select("SELECT (SELECT COUNT(*) FROM mes_dv_machinery WHERE deleted = 0) AS 设备台账总数, " +
            "(SELECT COUNT(*) FROM mes_dv_repair WHERE deleted = 0) AS 维修单总数")
    List<Map<String, Object>> equipmentSummary();

}
