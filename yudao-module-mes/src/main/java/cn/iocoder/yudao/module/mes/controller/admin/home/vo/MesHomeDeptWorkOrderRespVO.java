package cn.iocoder.yudao.module.mes.controller.admin.home.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * MES 首页 - 部门工单统计 Response VO
 */
@Schema(description = "管理后台 - MES 首页部门工单统计 Response VO")
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MesHomeDeptWorkOrderRespVO {

    @Schema(description = "部门名称", requiredMode = Schema.RequiredMode.REQUIRED, example = "针刺车间")
    private String deptName;

    @Schema(description = "工单数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "30")
    private Long count;

}
