package cn.iocoder.yudao.module.ai.controller.admin.sale.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "AI 销售订单草稿分页 Request VO")
public class AiSaleOrderDraftPageReqVO extends PageParam {

    @Schema(description = "状态：0 草稿 / 1 已提交 / 2 提交中")
    private Integer status;

    @Schema(description = "创建人编号（仅 super_admin 可用）")
    private Long userId;

    @Schema(description = "创建时间范围")
    private LocalDateTime[] createTime;
}
