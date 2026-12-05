package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - 销售订单导入任务 Response VO")
@Data
public class ErpSaleOrderImportTaskRespVO {

    @Schema(description = "任务编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Long id;

    @Schema(description = "文件名", requiredMode = Schema.RequiredMode.REQUIRED)
    private String fileName;

    @Schema(description = "状态", requiredMode = Schema.RequiredMode.REQUIRED, example = "DONE")
    private String status;

    @Schema(description = "总行数", example = "20")
    private Integer totalRows;

    @Schema(description = "成功行数", example = "17")
    private Integer successRows;

    @Schema(description = "失败行数", example = "3")
    private Integer failedRows;

    @Schema(description = "整体失败原因")
    private String errorMsg;

    @Schema(description = "创建时间", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDateTime createTime;

}