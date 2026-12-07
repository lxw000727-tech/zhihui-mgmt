package cn.iocoder.yudao.module.erp.enums.finance;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * ERP 发票业务类型枚举
 *
 * @author 智慧管理平台
 */
@Getter
@AllArgsConstructor
public enum ErpFinanceInvoiceBizTypeEnum {

    SALE_OUT(1, "销售出库"),
    PURCHASE_IN(2, "采购入库");

    private final Integer type;
    private final String name;

}
