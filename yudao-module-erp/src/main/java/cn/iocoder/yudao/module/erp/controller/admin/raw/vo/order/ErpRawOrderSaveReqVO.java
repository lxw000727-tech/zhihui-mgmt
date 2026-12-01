package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - ERP 原始订单接收/修正 Request VO")
@Data
public class ErpRawOrderSaveReqVO {

    @Schema(description = "编号（修正时必填）")
    private Long id;

    @Schema(description = "客户单号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "客户单号不能为空")
    private String customerNo;

    @Schema(description = "客户编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "客户编号不能为空")
    private Long customerId;

    @Schema(description = "来源渠道")
    private String sourceChannel;

    @Schema(description = "单据类型：1 要货计划 2 采购订单", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "单据类型不能为空")
    private Integer docType;

    @Schema(description = "原文件附件（接收后不可变）")
    private String fileUrl;

    @Schema(description = "接收时间")
    private LocalDateTime receivedTime;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "修正时的期望版本（乐观锁）")
    private Integer expectedVersion;

    @Schema(description = "明细行")
    @NotEmpty(message = "明细行不能为空")
    @Valid
    private List<Item> items;

    @Data
    public static class Item {

        @Schema(description = "行编号（修正既有行时必填）")
        private Long id;

        @Schema(description = "行号")
        private Integer lineNo;

        @Schema(description = "客户料号原文")
        private String customerItemCode;

        @Schema(description = "匹配的内部物料编号")
        private Long productId;

        @Schema(description = "原始数量", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "原始数量不能为空")
        private BigDecimal quantity;

        @Schema(description = "客户参考价（只提示，不作默认成交价）")
        private BigDecimal customerPrice;

        @Schema(description = "要求交付日期")
        private LocalDate deliveryDate;

    }

}