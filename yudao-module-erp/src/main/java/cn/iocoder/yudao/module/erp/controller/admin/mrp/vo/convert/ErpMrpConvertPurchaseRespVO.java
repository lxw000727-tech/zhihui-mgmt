package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - MRP 请购建议转采购订单 Response VO")
@Data
public class ErpMrpConvertPurchaseRespVO {

    @Schema(description = "采购订单编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "9001")
    private Long orderId;

    @Schema(description = "采购订单号", requiredMode = Schema.RequiredMode.REQUIRED, example = "CGDD20261202000001")
    private String orderNo;

}
