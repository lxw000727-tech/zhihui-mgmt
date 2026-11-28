package cn.iocoder.yudao.module.mes.controller.admin.wm.salesnotice.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - MES 发货通知单驳回 Request VO")
@Data
public class MesWmSalesNoticeRejectReqVO {

    @Schema(description = "编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1024")
    @NotNull(message = "发货通知单编号不能为空")
    private Long id;

    @Schema(description = "驳回原因", example = "数量与销售订单不符")
    private String rejectReason;

}
