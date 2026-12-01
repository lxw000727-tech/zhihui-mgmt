package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - ERP 原始订单转换 Request VO")
@Data
public class ErpRawOrderConvertReqVO {

    @Schema(description = "原始主单编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "原始主单编号不能为空")
    private Long rawOrderId;

    @Schema(description = "幂等键（重复提交返回首次结果）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "幂等键不能为空")
    private String idempotencyKey;

    @Schema(description = "下单时间", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "下单时间不能为空")
    private LocalDateTime orderTime;

    @Schema(description = "结算账户编号")
    private Long accountId;

    @Schema(description = "销售员编号")
    private Long saleUserId;

    @Schema(description = "优惠率，百分比")
    private BigDecimal discountPercent;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "待转换行", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "待转换行不能为空")
    @Valid
    private List<Item> items;

    @Data
    public static class Item {

        @Schema(description = "原始行编号", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "原始行编号不能为空")
        private Long rawItemId;

        @Schema(description = "本次转换数量", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "转换数量不能为空")
        private BigDecimal quantity;

        @Schema(description = "成交单价（必填且 > 0；缺价拦截，不默认 0，也不用客户参考价兜底）",
                requiredMode = Schema.RequiredMode.REQUIRED)
        private BigDecimal productPrice;

        @Schema(description = "税率，百分比")
        private BigDecimal taxPercent;

        @Schema(description = "行备注")
        private String remark;

    }

}