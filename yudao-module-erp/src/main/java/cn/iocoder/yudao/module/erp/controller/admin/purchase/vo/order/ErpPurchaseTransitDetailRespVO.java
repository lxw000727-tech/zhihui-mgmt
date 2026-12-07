package cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 采购在途明细 Response VO（平台定制）
 *
 * 一行 = 一条仍有未到数量的已审核采购订单行
 *
 * @author 智慧管理平台
 */
@Schema(description = "管理后台 - 采购在途明细 Response VO")
@Data
public class ErpPurchaseTransitDetailRespVO {

    @Schema(description = "采购订单编号", example = "1024")
    private Long orderId;

    @Schema(description = "采购订单号", requiredMode = Schema.RequiredMode.REQUIRED, example = "CGDD202611290001")
    private String orderNo;

    @Schema(description = "供应商编号", example = "1")
    private Long supplierId;

    @Schema(description = "供应商名称", example = "智慧管理平台供应商")
    private String supplierName;

    @Schema(description = "未到数量（订单行数量 - 已入库数量）", requiredMode = Schema.RequiredMode.REQUIRED, example = "10.00")
    private BigDecimal notInCount;

    @Schema(description = "采购时间（取采购订单头的采购时间）")
    private LocalDateTime orderTime;

}
