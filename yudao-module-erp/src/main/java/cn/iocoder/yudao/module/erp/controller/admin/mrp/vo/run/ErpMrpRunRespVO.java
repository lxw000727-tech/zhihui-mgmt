package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - ERP MRP 运算批次 Response VO")
@Data
public class ErpMrpRunRespVO {

    @Schema(description = "编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Long id;

    @Schema(description = "运算单号", requiredMode = Schema.RequiredMode.REQUIRED, example = "MRP20261202000001")
    private String no;

    @Schema(description = "状态：0 已计算 1 已生成建议 2 已作废", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    private Integer status;

    @Schema(description = "需求范围快照（订单号列表）", example = "XSDD20261201000001,XSDD20261201000002")
    private String demandScope;

    @Schema(description = "运算时间")
    private LocalDateTime runTime;

    @Schema(description = "备注")
    private String remark;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

}
