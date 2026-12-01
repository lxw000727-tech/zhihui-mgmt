package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - ERP 原始订单分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
public class ErpRawOrderPageReqVO extends PageParam {

    @Schema(description = "客户单号")
    private String customerNo;

    @Schema(description = "客户编号")
    private Long customerId;

    @Schema(description = "单据类型：1 要货计划 2 采购订单")
    private Integer docType;

    @Schema(description = "状态：0 未转 1 部分转 2 全转 3 关闭 4 作废")
    private Integer status;

    @Schema(description = "来源渠道")
    private String sourceChannel;

    @Schema(description = "接收时间")
    private LocalDateTime[] receivedTime;

}