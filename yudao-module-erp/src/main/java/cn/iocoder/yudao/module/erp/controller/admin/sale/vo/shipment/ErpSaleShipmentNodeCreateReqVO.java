package cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - ERP 发运节点登记 Request VO（拓普定制，9.9）")
@Data
public class ErpSaleShipmentNodeCreateReqVO {

    @Schema(description = "发运单编号", requiredMode = Schema.RequiredMode.REQUIRED, example = "1")
    @NotNull(message = "发运单编号不能为空")
    private Long id;

    @Schema(description = "节点状态：1已装车/2已发运运输中/3已到达/4已签收/5部分签收/6拒收", requiredMode = Schema.RequiredMode.REQUIRED, example = "3")
    @NotNull(message = "节点状态不能为空")
    private Integer nodeStatus;

    @Schema(description = "节点发生时间（不得晚于当前时间、不得早于上一节点）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "节点发生时间不能为空")
    private LocalDateTime occurTime;

    @Schema(description = "地点文本", example = "嘉兴中转仓")
    private String location;

    @Schema(description = "备注（异常节点必填原因）", example = "高速拥堵晚到2小时")
    private String remark;

    @Schema(description = "来源：1手工登记/2系统自动（默认1）", example = "1")
    private Integer source;

    @Schema(description = "签收明细（节点 4/5/6 必填，联动签收逻辑同一事务）")
    private List<ErpSaleShipmentSignReqVO.Item> signItems;

    @Schema(description = "签收人（节点 4/5/6 必填）", example = "王五")
    private String signPerson;

    @Schema(description = "是否点完成（联动签收时透传）", example = "true")
    private Boolean finish;

}
