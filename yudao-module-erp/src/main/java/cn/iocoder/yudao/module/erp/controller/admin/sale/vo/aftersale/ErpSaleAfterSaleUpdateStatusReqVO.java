package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema(description = "售后记录状态流转 Request VO")
public class ErpSaleAfterSaleUpdateStatusReqVO {
    @NotNull(message = "记录编号不能为空")
    private Long id;
    @NotNull(message = "目标状态不能为空")
    @Schema(description = "1处理中 2已关闭")
    private Integer status;
    private String result;
}
