package cn.iocoder.yudao.module.mes.enums.wm;

import cn.iocoder.yudao.framework.common.core.ArrayValuable;
import cn.iocoder.yudao.module.mes.enums.MesOrderStatusConstants;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * MES 发货通知单状态枚举
 *
 * @author 拓普 ERP
 */
@Getter
@AllArgsConstructor
public enum MesWmSalesNoticeStatusEnum implements ArrayValuable<Integer> {

    /**
     * 草稿
     *
     * 对应 MesWmSalesNoticeService#createSalesNotice 方法
     */
    PREPARE(MesOrderStatusConstants.PREPARE, "草稿"),
    /**
     * 待审核
     *
     * 对应 MesWmSalesNoticeService#submitSalesNotice 方法，审核通过后进入待出库
     */
    APPROVING(MesOrderStatusConstants.APPROVING, "待审核"),
    /**
     * 待出库（审核通过），对接 wm 模块的 MesWmProductSalesDO 后续流程
     *
     * 对应 MesWmSalesNoticeService#approveSalesNotice 方法
     */
    APPROVED(MesOrderStatusConstants.APPROVED, "待出库"),
    /**
     * 已完成：关联的销售出库单全部出库完成
     *
     * 对应 MesWmSalesNoticeService#tryFinishSalesNotice 方法
     */
    FINISHED(MesOrderStatusConstants.FINISHED, "已完成");

    public static final Integer[] ARRAYS = Arrays.stream(values()).map(MesWmSalesNoticeStatusEnum::getStatus).toArray(Integer[]::new);

    /**
     * 状态值
     */
    private final Integer status;
    /**
     * 状态名
     */
    private final String name;

    @Override
    public Integer[] array() {
        return ARRAYS;
    }

}
