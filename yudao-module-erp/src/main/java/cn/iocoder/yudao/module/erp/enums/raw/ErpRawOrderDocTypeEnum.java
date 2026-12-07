package cn.iocoder.yudao.module.erp.enums.raw;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * ERP 原始订单单据类型枚举
 *
 * @author 智慧管理平台
 */
@Getter
@AllArgsConstructor
public enum ErpRawOrderDocTypeEnum {

    REQUISITION_PLAN(1, "要货计划"),
    PURCHASE_ORDER(2, "采购订单");

    private final Integer type;
    private final String name;

    public static boolean isValid(Integer type) {
        return REQUISITION_PLAN.getType().equals(type) || PURCHASE_ORDER.getType().equals(type);
    }

}