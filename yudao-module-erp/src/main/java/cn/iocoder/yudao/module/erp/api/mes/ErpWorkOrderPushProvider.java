package cn.iocoder.yudao.module.erp.api.mes;

import cn.iocoder.yudao.module.erp.api.mes.dto.ErpWorkOrderPushResultDTO;

/**
 * ERP MRP → MES 工单下推 Provider
 *
 * 模块依赖方向为 mes → erp：接口定义在 ERP，由 MES 模块实现。
 * 用途：MRP「工单建议」转正式工时，**复用** MES 既有的销售订单下推桥接入口
 * （{@code MesProWorkOrderErpBridge#createWorkOrdersFromSaleOrder}），
 * 从而沿用其剩余量口径与防超推能力，不另开建单通道。
 *
 * @author 智慧管理平台
 */
public interface ErpWorkOrderPushProvider {

    /**
     * 按销售订单下推生产工单（口径与人工下推完全一致，含行锁串行化与剩余量扣减）
     *
     * @param orderId ERP 销售订单编号
     * @return 下推结果
     */
    ErpWorkOrderPushResultDTO pushBySaleOrder(Long orderId);

}
