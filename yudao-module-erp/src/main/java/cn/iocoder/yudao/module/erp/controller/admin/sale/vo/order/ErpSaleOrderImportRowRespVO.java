package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "管理后台 - 销售订单导入行 Response VO")
@Data
public class ErpSaleOrderImportRowRespVO {

    @Schema(description = "行编号", example = "1")
    private Long id;

    @Schema(description = "Excel 行号", example = "2")
    private Integer rowNo;

    @Schema(description = "状态：TODO/DONE/FAILED", example = "DONE")
    private String status;

    @Schema(description = "客户名称")
    private String customerName;

    @Schema(description = "产品名称")
    private String productName;

    @Schema(description = "数量")
    private String quantity;

    @Schema(description = "单价")
    private String price;

    @Schema(description = "生成的订单编号")
    private Long orderId;

    @Schema(description = "错误码（与手工建单同码）")
    private Integer errorCode;

    @Schema(description = "失败原因")
    private String errorMsg;

}