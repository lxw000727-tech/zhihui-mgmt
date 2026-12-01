package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "管理后台 - ERP 原始订单关闭结果 Response VO")
@Data
public class ErpRawOrderCloseRespVO {

    private Long id;
    private String customerNo;
    private Integer version;
    private Integer status;

    /** 关闭时提示：已生成但尚未执行的系统单（未审核，或已审核但未出库） */
    @Schema(description = "已生成的未执行系统单")
    private List<PendingSaleOrder> pendingSaleOrders;

    @Data
    public static class PendingSaleOrder {
        private Long id;
        private String no;
        private Integer status;
        private BigDecimal outCount;
    }

}