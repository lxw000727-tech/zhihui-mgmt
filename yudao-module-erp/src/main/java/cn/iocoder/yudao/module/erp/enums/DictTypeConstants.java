package cn.iocoder.yudao.module.erp.enums;

/**
 * ERP 字典类型的枚举类
 *
 * @author 智慧管理平台
 */
public interface DictTypeConstants {

    String AUDIT_STATUS = "erp_audit_status"; // 审核状态
    String STOCK_RECORD_BIZ_TYPE = "erp_stock_record_biz_type"; // 库存明细的业务类型

    // ========== 平台定制：发运管理 ==========
    String DELIVERY_METHOD = "erp_delivery_method"; // 配送方式
    String FREIGHT_BEAR_TYPE = "erp_freight_bear_type"; // 运费承担方
    String SALE_SIGN_STATUS = "erp_sale_sign_status"; // 签收状态
    String SHIPMENT_NODE_STATUS = "erp_shipment_node_status"; // 发运节点状态

}
