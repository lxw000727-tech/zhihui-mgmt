package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - 发运通知 Response VO")
@Data
public class ErpShipmentNotifyRespVO {

    @Schema(description = "编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    private Long id;

    @Schema(description = "发运单编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "12")
    private Long shipmentId;

    @Schema(description = "发运单号", example = "YF202612050001")
    private String shipmentNo;

    @Schema(description = "销售订单编号", example = "15123")
    private Long orderId;

    @Schema(description = "销售订单号", example = "XSDD20261205000003")
    private String orderNo;

    @Schema(description = "节点类型", requiredMode = Schema.RequiredMode.REQUIRED, example = "SHIPPED")
    private String nodeType;

    @Schema(description = "节点发生时间")
    private LocalDateTime nodeTime;

    @Schema(description = "标题", requiredMode = Schema.RequiredMode.REQUIRED)
    private String title;

    @Schema(description = "正文", requiredMode = Schema.RequiredMode.REQUIRED)
    private String content;

    @Schema(description = "是否已读", requiredMode = Schema.RequiredMode.REQUIRED, example = "false")
    private Boolean readStatus;

    @Schema(description = "阅读时间")
    private LocalDateTime readTime;

    @Schema(description = "创建时间", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDateTime createTime;

}