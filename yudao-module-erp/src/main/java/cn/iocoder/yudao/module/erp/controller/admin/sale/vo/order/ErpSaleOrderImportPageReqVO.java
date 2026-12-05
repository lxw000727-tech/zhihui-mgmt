package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Schema(description = "管理后台 - 销售订单导入任务分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpSaleOrderImportPageReqVO extends PageParam {

    @Schema(description = "状态：TODO/PROCESSING/DONE/PARTIAL_FAILED/FAILED", example = "DONE")
    private String status;

    @Schema(description = "文件名（模糊）", example = "订单导入.xlsx")
    private String fileName;

}