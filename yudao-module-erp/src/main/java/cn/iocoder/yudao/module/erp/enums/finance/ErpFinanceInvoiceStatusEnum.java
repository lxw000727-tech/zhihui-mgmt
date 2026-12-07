package cn.iocoder.yudao.module.erp.enums.finance;

import cn.iocoder.yudao.framework.common.core.ArrayValuable;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * ERP 发票状态枚举
 *
 * @author 智慧管理平台
 */
@Getter
@AllArgsConstructor
public enum ErpFinanceInvoiceStatusEnum implements ArrayValuable<Integer> {

    NORMAL(0, "正常"),
    VOIDED(1, "已作废");

    public static final Integer[] ARRAYS = Arrays.stream(values())
            .map(ErpFinanceInvoiceStatusEnum::getStatus).toArray(Integer[]::new);

    private final Integer status;
    private final String name;

    @Override
    public Integer[] array() {
        return ARRAYS;
    }

}
