package cn.iocoder.yudao.module.system.enums.payroll;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 薪酬状态枚举
 */
@Getter
@AllArgsConstructor
public enum HrPayrollStatusEnum {

    DRAFT(0, "草稿"),
    TO_REVIEW(1, "待财务复核"),
    TO_PAY(2, "待发放"),
    PAID(3, "已发放");

    private final Integer status;
    private final String name;

}
