package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "管理后台 - ERP 销售发运单创建 Request VO（平台定制）")
@Data
public class ErpSaleShipmentCreateReqVO {

    @Schema(description = "销售出库单编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "15587")
    @NotNull(message = "销售出库单编号不能为空")
    private Long outId;

    @Schema(description = "发货通知单编码快照（可空，前端从通知单带入）", example = "TZFH20261129001")
    private String noticeCode;

    @Schema(description = "配送方式：1厂家配送自有车/2第三方物流托运/3送中转仓VMI/4客户自提", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "配送方式不能为空")
    private Integer deliveryMethod;

    @Schema(description = "承运商（方式2必填；方式1可填自有车队名）", example = "顺丰速运")
    private String carrierName;

    @Schema(description = "承运商编号（预留）", example = "1")
    private Long carrierId;

    @Schema(description = "车牌（方式1必填，方式4为提货车牌）", example = "浙A12345")
    private String vehiclePlate;

    @Schema(description = "司机姓名（方式1必填）", example = "张三")
    private String driverName;

    @Schema(description = "司机电话（方式1必填）", example = "13800000000")
    private String driverPhone;

    @Schema(description = "运单号（方式2可空后补）", example = "SF123456789")
    private String waybillNo;

    @Schema(description = "提货人（方式4必填）", example = "李四")
    private String pickupPerson;

    @Schema(description = "提货人电话（方式4必填）", example = "13900000000")
    private String pickupPhone;

    @Schema(description = "中转仓编号（方式3必填）", example = "8002")
    private Long destWarehouseId;

    @Schema(description = "收货人快照（默认带入发货通知单，落库后不随源变更）", example = "王五")
    private String consigneeName;

    @Schema(description = "收货人电话快照", example = "13700000000")
    private String consigneeTelephone;

    @Schema(description = "收货地址快照", example = "浙江省嘉兴市XX路1号")
    private String consigneeAddress;

    @Schema(description = "运费金额（仅登记）", example = "500.00")
    @DecimalMin(value = "0", message = "运费金额不能为负数")
    private BigDecimal freightAmount;

    @Schema(description = "运费承担方：1厂家承担/2厂家代垫客户承担/3客户到付", example = "1")
    private Integer freightBearType;

    @Schema(description = "备注", example = "当日送达")
    private String remark;

    @Schema(description = "发运明细（outItemId + 本次发运数量）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "发运明细不能为空")
    private List<Item> items;

    @Schema(description = "管理后台 - 发运明细 Item")
    @Data
    public static class Item {

        @Schema(description = "销售出库单行编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "12157")
        @NotNull(message = "出库单行编号不能为空")
        private Long outItemId;

        @Schema(description = "本次发运数量", requiredMode = Schema.RequiredMode.REQUIRED, example = "10.00")
        @NotNull(message = "本次发运数量不能为空")
        @DecimalMin(value = "0.01", message = "本次发运数量必须大于 0")
        private BigDecimal count;

        @Schema(description = "备注", example = "当日送达")
        private String remark;

    }

}
