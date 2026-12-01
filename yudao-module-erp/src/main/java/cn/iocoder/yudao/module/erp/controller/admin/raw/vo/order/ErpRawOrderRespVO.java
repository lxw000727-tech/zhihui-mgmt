package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - ERP 原始订单 Response VO")
@Data
public class ErpRawOrderRespVO {

    private Long id;
    private String customerNo;
    private Long customerId;
    private String customerName;
    private String sourceChannel;
    private Integer docType;
    private Integer version;
    private String fileUrl;
    private LocalDateTime receivedTime;
    private Integer status;
    private String remark;
    private String creator;
    private LocalDateTime createTime;
    private List<Item> items;

    @Data
    public static class Item {

        private Long id;
        private Integer lineNo;
        private String customerItemCode;
        private Long productId;
        private String productName;
        private String productBarCode;
        private BigDecimal quantity;
        private BigDecimal customerPrice;
        private LocalDate deliveryDate;
        private Integer status;
        /** 已转有效量（映射汇总，反向映射为负自动扣减） */
        private BigDecimal convertedQuantity;
        /** 剩余可转量 = quantity - convertedQuantity */
        private BigDecimal remainingQuantity;
        /** 已生成的系统单数量（去重） */
        private Integer convertedOrderCount;
        /** 已生成的系统单号（逗号分隔，便于追溯） */
        private String convertedOrderNos;

    }

}