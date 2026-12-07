package cn.iocoder.yudao.module.mes.service.pro.workorder;

import cn.iocoder.yudao.module.erp.api.mes.ErpWorkOrderPushProvider;
import cn.iocoder.yudao.module.erp.api.mes.dto.ErpWorkOrderPushResultDTO;
import cn.iocoder.yudao.module.mes.controller.admin.pro.workorder.vo.MesProWorkOrderErpBridgeRespVO;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

/**
 * ERP MRP → MES 工单下推 Provider 实现
 *
 * 直接委托 {@link MesProWorkOrderErpBridge#createWorkOrdersFromSaleOrder(Long)}：
 * 与人工下推走同一入口、同一行锁与剩余量口径，MRP 转单不会绕过防超推。
 *
 * @author 智慧管理平台
 */
@Service
@Validated
public class MesWorkOrderPushProvider implements ErpWorkOrderPushProvider {

    @Resource
    private MesProWorkOrderErpBridge workOrderErpBridge;

    @Override
    public ErpWorkOrderPushResultDTO pushBySaleOrder(Long orderId) {
        MesProWorkOrderErpBridgeRespVO result = workOrderErpBridge.createWorkOrdersFromSaleOrder(orderId);
        ErpWorkOrderPushResultDTO dto = new ErpWorkOrderPushResultDTO();
        dto.setCreatedCount(result.getCreatedCount());
        dto.setSkippedCount(result.getSkippedCount());
        dto.setWorkOrderCodes(result.getWorkOrderCodes());
        return dto;
    }

}
