package cn.iocoder.yudao.module.mes.controller.admin.wm.productsales.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - MES 销售出库单分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MesWmProductSalesPageReqVO extends PageParam {

    @Schema(description = "出库单号", example = "PS2026030001")
    private String code;

    @Schema(description = "单关键字：出库单号 code、ERP 出库单号 erp_out_no、发货通知单号（关联发货通知单 code）"
            + "三字段合一的 OR 组（%/_/! 按字面匹配；空白视为不传；超 100 字符截断）", example = "XSCK")
    private String keyword;

    @Schema(description = "ERP 出库单号，模糊匹配（高级检索独立参数）", example = "XSCK20261130000005")
    private String erpOutNo;

    @Schema(description = "发货通知单号，模糊匹配（高级检索独立参数；发货通知单已逻辑删除或属其它租户时不匹配）",
            example = "XSFH20261130000001")
    private String noticeCode;

    @Schema(description = "出库单名称", example = "产品出库单")
    private String name;

    @Schema(description = "销售订单编号", example = "SO202603010001")
    private String salesOrderCode;

    @Schema(description = "客户编号", example = "1")
    private Long clientId;

    @Schema(description = "状态", example = "0")
    private Integer status;

    @Schema(description = "计划发货日期")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] shipmentDate;

}
