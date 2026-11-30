package cn.iocoder.yudao.module.mes.controller.admin.wm.itemreceipt.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.framework.common.util.date.DateUtils.FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND;

@Schema(description = "管理后台 - MES 采购入库单分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class MesWmItemReceiptPageReqVO extends PageParam {

    @Schema(description = "入库单编码", example = "IR2026020001")
    private String code;

    @Schema(description = "单关键字：入库单编码 code、采购订单号 purchase_order_code（多字段 OR，%/_/! 按字面匹配；"
            + "空白视为不传；超 100 字符截断）", example = "IR2026")
    private String keyword;

    @Schema(description = "采购订单号，模糊匹配（高级检索独立参数）", example = "CGDD20261130000003")
    private String purchaseOrderCode;

    @Schema(description = "单据状态，与页面状态列字典 mes_wm_item_receipt_status 的取值一致（0 草稿/1 待上架/2 待执行入库/3 已完成/4 已取消）",
            example = "3")
    private Integer status;

    @Schema(description = "入库单名称", example = "钢板入库单")
    private String name;

    @Schema(description = "供应商编号", example = "1")
    private Long vendorId;

    @Schema(description = "入库日期")
    @DateTimeFormat(pattern = FORMAT_YEAR_MONTH_DAY_HOUR_MINUTE_SECOND)
    private LocalDateTime[] receiptDate;

}
