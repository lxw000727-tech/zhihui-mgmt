package cn.iocoder.yudao.module.ai.controller.admin.sale.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Schema(description = "AI 销售订单草稿分页 Response VO")
public class AiSaleOrderDraftPageRespVO {
    private Long id;
    private LocalDateTime createTime;
    @Schema(description = "来源全文摘要（前 100 字）")
    private String sourceSummary;
    private Long customerId;
    private String customerName;
    private BigDecimal totalAmount;
    private Integer itemCount;
    private Integer status;
    private Long submittedOrderId;
    private String submittedOrderNo;
}
