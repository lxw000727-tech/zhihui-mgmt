package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;

@Schema(description = "管理后台 - ERP 客户物料对照 Response VO")
@Data
public class ErpCustomerItemMapRespVO {

    private Long id;
    private Long customerId;
    private String customerName;
    private String customerItemCode;
    private Long productId;
    private String productName;
    private LocalDate effectiveStart;
    private LocalDate effectiveEnd;
    private Integer status;

}