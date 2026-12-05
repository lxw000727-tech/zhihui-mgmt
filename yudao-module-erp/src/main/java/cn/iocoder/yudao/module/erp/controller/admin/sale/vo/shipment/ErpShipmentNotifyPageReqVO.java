package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Schema(description = "管理后台 - 我的发运通知分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpShipmentNotifyPageReqVO extends PageParam {

    @Schema(description = "是否已读", example = "false")
    private Boolean readStatus;

    @Schema(description = "节点类型：LOADED/SHIPPED/SIGNED", example = "SHIPPED")
    private String nodeType;

    @Schema(description = "发运单号（模糊）", example = "YF202612050001")
    private String shipmentNo;

}