package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "管理后台 - ERP 发运单签收登记 Request VO（拓普定制）")
@Data
public class ErpSaleShipmentSignReqVO {

    @Schema(description = "发运单编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "发运单编号不能为空")
    private Long id;

    @Schema(description = "签收人", requiredMode = Schema.RequiredMode.REQUIRED, example = "王五")
    @NotNull(message = "签收人不能为空")
    private String signPerson;

    @Schema(description = "是否点完成（true 时每行必须 signed+rejected=count，差额强制归类 rejected）", example = "true")
    private Boolean finish;

    @Schema(description = "签收明细（逐行登记）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "签收明细不能为空")
    private List<Item> items;

    @Schema(description = "管理后台 - 签收明细 Item")
    @Data
    public static class Item {

        @Schema(description = "发运明细行编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
        @NotNull(message = "发运明细行编号不能为空")
        private Long itemId;

        @Schema(description = "本次登记签收数量", example = "6.00")
        private BigDecimal signedCount;

        @Schema(description = "本次登记拒收/少货数量", example = "4.00")
        private BigDecimal rejectedCount;

        @Schema(description = "少货/拒收原因（差额强制归类时必填）", example = "外包装破损拒收2箱")
        private String remark;

    }

}
