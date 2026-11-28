package cn.iocoder.yudao.module.mes.controller.admin.home.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

/**
 * MES 首页 - 出入库趋势 Response VO
 */
@Schema(description = "管理后台 - MES 首页出入库趋势 Response VO")
@Data
public class MesHomeIoTrendRespVO {

    @Schema(description = "日期", requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-10-23")
    private String date;

    @Schema(description = "入库数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "1200")
    private BigDecimal inQuantity;

    @Schema(description = "出库数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "980")
    private BigDecimal outQuantity;

}
