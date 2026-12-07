package cn.iocoder.yudao.module.erp.enums.mrp;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * ERP MRP 建议类型枚举
 *
 * @author 智慧管理平台
 */
@Getter
@AllArgsConstructor
public enum ErpMrpSuggestionTypeEnum {

    PURCHASE_REQUEST(1, "请购"),
    WORK_ORDER(2, "工单");

    /**
     * 类型
     */
    private final Integer type;
    /**
     * 名称
     */
    private final String name;

}
