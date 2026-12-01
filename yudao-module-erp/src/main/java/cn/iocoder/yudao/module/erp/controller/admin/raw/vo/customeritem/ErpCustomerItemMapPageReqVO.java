package cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Schema(description = "管理后台 - ERP 客户物料对照分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
public class ErpCustomerItemMapPageReqVO extends PageParam {

    @Schema(description = "客户编号")
    private Long customerId;

    @Schema(description = "客户料号")
    private String customerItemCode;

    @Schema(description = "内部物料编号")
    private Long productId;

    @Schema(description = "状态：0 启用 1 停用")
    private Integer status;

}