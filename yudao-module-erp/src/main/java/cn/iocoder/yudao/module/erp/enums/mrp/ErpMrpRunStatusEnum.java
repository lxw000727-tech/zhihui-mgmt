package cn.iocoder.yudao.module.erp.enums.mrp;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * ERP MRP 运算批次状态枚举
 *
 * @author 智慧管理平台
 */
@Getter
@AllArgsConstructor
public enum ErpMrpRunStatusEnum {

    CALCULATED(0, "已计算"),
    SUGGESTED(1, "已生成建议"),
    VOIDED(2, "已作废");

    /**
     * 状态
     */
    private final Integer status;
    /**
     * 名称
     */
    private final String name;

}
