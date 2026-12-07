package cn.iocoder.yudao.module.mes.listener.shipment;

import cn.iocoder.yudao.module.erp.api.event.ErpSaleShipmentCarrierEvent;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.productsales.MesWmProductSalesMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 发运单承运信息回填监听器（平台定制，规格书第⑨项 9.x）
 *
 * 按 erpOutNo 单向回填 MES mes_wm_product_sales 的 carrier/shippingNumber：
 * 回填失败只记日志不回滚发运；禁止反向同步、禁止双录入口
 *
 * @author 智慧管理平台
 */
@Component
@Slf4j
public class MesSaleShipmentCarrierListener {

    @Resource
    private MesWmProductSalesMapper productSalesMapper;

    @EventListener
    public void onShipmentCarrierEvent(ErpSaleShipmentCarrierEvent event) {
        try {
            int updateCount = productSalesMapper.updateCarrierByErpOutNo(
                    event.getOutNo(), event.getCarrierName(), event.getWaybillNo());
            if (updateCount == 0) {
                log.warn("[onShipmentCarrierEvent] 未找到 erpOutNo={} 的 MES 产品销售单，跳过承运回填", event.getOutNo());
            }
        } catch (Exception ex) {
            // 回填失败只记日志不回滚发运（规格书：单向回填，失败不阻断主流程）
            log.error("[onShipmentCarrierEvent] 回填 MES 承运信息失败 outNo={}", event.getOutNo(), ex);
        }
    }

}
