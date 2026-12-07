package cn.iocoder.yudao.module.erp.api.event;

import lombok.Data;
import org.springframework.context.ApplicationEvent;

/**
 * 发运单承运信息变更 Event（平台定制）
 *
 * 发布时机：发运单发运、运单号补录之后（同步事件）
 * 用途：MES 模块按 erpOutNo 单向回填 MesWmProductSalesDO 的 carrier/shippingNumber；
 * 监听方失败只记日志不回滚发运，禁止反向同步、禁止双录入口
 *
 * @author 智慧管理平台
 */
@Data
public class ErpSaleShipmentCarrierEvent extends ApplicationEvent {

    /**
     * 销售出库单编号
     */
    private Long outId;
    /**
     * 销售出库单号（MES mes_wm_product_sales.erp_out_no 关联键）
     */
    private String outNo;
    /**
     * 承运商名称
     */
    private String carrierName;
    /**
     * 运单号（可为 null，表示清空/未定）
     */
    private String waybillNo;

    public ErpSaleShipmentCarrierEvent(Object source) {
        super(source);
    }

}
