package cn.iocoder.yudao.module.erp.enums.finance;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * ERP 发票类型枚举
 *
 * @author 智慧管理平台
 */
@Getter
@AllArgsConstructor
public enum ErpFinanceInvoiceTypeEnum {

    OUTPUT(1, "销项"),
    INPUT(2, "进项");

    private final Integer type;
    private final String name;

}
