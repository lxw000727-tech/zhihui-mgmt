package cn.iocoder.yudao.module.erp.enums.raw;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * ERP 原始订单行状态枚举
 *
 * @author 智慧管理平台
 */
@Getter
@AllArgsConstructor
public enum ErpRawOrderItemStatusEnum {

    PENDING(0, "未转"),
    PARTIAL(1, "部分转"),
    CONVERTED(2, "全转"),
    CANCELED(3, "取消"),
    CLOSED(4, "关闭");

    private final Integer status;
    private final String name;

}