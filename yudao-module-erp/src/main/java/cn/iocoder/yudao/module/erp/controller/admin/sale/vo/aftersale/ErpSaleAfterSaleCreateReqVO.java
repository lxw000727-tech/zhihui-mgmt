package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema(description = "售后/索赔记录创建 Request VO")
public class ErpSaleAfterSaleCreateReqVO {
    @NotNull(message = "销售订单编号不能为空")
    private Long orderId;
    @NotNull(message = "类型不能为空")
    @Schema(description = "1质量索赔 2补发 3维修 9其他")
    private Integer type;
    @NotBlank(message = "问题描述不能为空")
    private String description;
    private String relatedNo;
}
