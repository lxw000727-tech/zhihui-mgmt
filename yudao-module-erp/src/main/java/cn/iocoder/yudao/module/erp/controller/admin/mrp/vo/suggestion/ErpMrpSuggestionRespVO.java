package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Schema(description = "管理后台 - ERP MRP 建议 Response VO")
@Data
public class ErpMrpSuggestionRespVO {

    @Schema(description = "编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Long id;

    @Schema(description = "运算批次编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Long runId;

    @Schema(description = "建议类型：1 请购 2 工单", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Integer suggestionType;

    @Schema(description = "ERP 产品编号", example = "1024")
    private Long productId;

    @Schema(description = "物料编码", example = "WL001")
    private String itemCode;

    @Schema(description = "毛需求（计算快照）", example = "10.00")
    private BigDecimal grossCount;

    @Schema(description = "可用量（库存 - 预留，计算快照）", example = "3.00")
    private BigDecimal stockAvailable;

    @Schema(description = "采购在途（计算快照）", example = "0.00")
    private BigDecimal transitCount;

    @Schema(description = "净需求（计算快照）", example = "7.00")
    private BigDecimal netCount;

    @Schema(description = "建议量", example = "7.00")
    private BigDecimal suggestCount;

    @Schema(description = "需求来源订单号", example = "XSDD20261201000001")
    private String sourceOrderNos;

    @Schema(description = "状态：0 待确认 1 已转正式单 2 已作废", requiredMode = Schema.RequiredMode.REQUIRED, example = "0")
    private Integer status;

    @Schema(description = "转出的正式单号", example = "CGDD20261202000001")
    private String bizNo;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

}
