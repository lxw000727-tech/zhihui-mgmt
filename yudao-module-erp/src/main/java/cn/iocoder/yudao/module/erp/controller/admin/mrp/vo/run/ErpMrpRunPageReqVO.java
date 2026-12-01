package cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - ERP MRP 运算批次分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpMrpRunPageReqVO extends PageParam {

    @Schema(description = "运算单号", example = "MRP20261202000001")
    private String no;

    @Schema(description = "状态：0 已计算 1 已生成建议 2 已作废", example = "1")
    private Integer status;

    @Schema(description = "运算时间")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] runTime;

}
