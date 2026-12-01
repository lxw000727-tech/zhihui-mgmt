package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Schema(description = "管理后台 - ERP MRP 建议分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpMrpSuggestionPageReqVO extends PageParam {

    @Schema(description = "运算批次编号", example = "1")
    private Long runId;

    @Schema(description = "建议类型：1 请购 2 工单", example = "1")
    private Integer suggestionType;

    @Schema(description = "状态：0 待确认 1 已转正式单 2 已作废", example = "0")
    private Integer status;

    @Schema(description = "物料编码", example = "WL001")
    private String itemCode;

}
