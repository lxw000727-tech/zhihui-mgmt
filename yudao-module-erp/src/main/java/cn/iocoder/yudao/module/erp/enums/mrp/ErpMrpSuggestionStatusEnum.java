package cn.iocoder.yudao.module.erp.enums.mrp;

import cn.iocoder.yudao.framework.common.core.ArrayValuable;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * ERP MRP 建议状态枚举
 *
 * @author 智慧管理平台
 */
@Getter
@AllArgsConstructor
public enum ErpMrpSuggestionStatusEnum implements ArrayValuable<Integer> {

    PENDING(0, "待确认"),
    CONVERTED(1, "已转正式单"),
    VOIDED(2, "已作废");

    public static final Integer[] ARRAYS = Arrays.stream(values()).map(ErpMrpSuggestionStatusEnum::getStatus).toArray(Integer[]::new);

    /**
     * 状态
     */
    private final Integer status;
    /**
     * 名称
     */
    private final String name;

    @Override
    public Integer[] array() {
        return ARRAYS;
    }

}
