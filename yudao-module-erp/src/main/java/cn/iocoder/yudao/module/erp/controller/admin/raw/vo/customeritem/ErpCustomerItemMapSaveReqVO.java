package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;

@Schema(description = "管理后台 - ERP 客户物料对照新增/修改 Request VO")
@Data
public class ErpCustomerItemMapSaveReqVO {

    @Schema(description = "编号")
    private Long id;

    @Schema(description = "客户编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "客户编号不能为空")
    private Long customerId;

    @Schema(description = "客户料号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "客户料号不能为空")
    private String customerItemCode;

    @Schema(description = "内部物料编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "内部物料编号不能为空")
    private Long productId;

    @Schema(description = "生效开始日期", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "生效开始日期不能为空")
    private LocalDate effectiveStart;

    @Schema(description = "生效结束日期（空=长期）")
    private LocalDate effectiveEnd;

    @Schema(description = "状态：0 启用 1 停用")
    private Integer status;

}