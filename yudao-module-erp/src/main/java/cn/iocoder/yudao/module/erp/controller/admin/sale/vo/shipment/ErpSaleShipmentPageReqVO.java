package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - ERP 销售发运单分页 Request VO（平台定制）")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpSaleShipmentPageReqVO extends PageParam {

    @Schema(description = "发运单号，模糊匹配", example = "FY20261129001")
    private String no;

    @Schema(description = "销售出库单编号", example = "15587")
    private Long outId;

    @Schema(description = "出库单号，模糊匹配", example = "XSCK20260001")
    private String outNo;

    @Schema(description = "销售订单号，模糊匹配", example = "XSDD20260009")
    private String orderNo;

    @Schema(description = "配送方式：1厂家配送自有车/2第三方物流托运/3送中转仓VMI/4客户自提", example = "1")
    private Integer deliveryMethod;

    @Schema(description = "发运状态：0待装车/1已装车待发运/2在途/3已完成/4已取消", example = "0")
    private Integer status;

    @Schema(description = "运单号，模糊匹配（方式2凭运单号查单）", example = "SF123456789")
    private String waybillNo;

    @Schema(description = "单关键字：发运单号 no、销售出库单号 outNo、销售订单号 orderNo 三字段合一的 OR 组"
            + "（%/_/! 按字面匹配；空白视为不传；超 100 字符截断）。原 no / outNo / orderNo 三个独立参数保留不变",
            example = "XSCK")
    private String keyword;

    @Schema(description = "创建时间范围（批 A1 / D5：沿用 ERP 模块既有日期范围风格，闭区间）")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] createTime;

}
