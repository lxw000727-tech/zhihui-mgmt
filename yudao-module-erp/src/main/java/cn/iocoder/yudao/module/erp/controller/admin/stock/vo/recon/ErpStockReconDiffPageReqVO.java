package cn.iocoder.yudao.module.erp.controller.admin.stock.vo.recon;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Schema(description = "管理后台 - ERP 库存对账差异分页 Request VO")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class ErpStockReconDiffPageReqVO extends PageParam {

    @Schema(description = "巡检批次号")
    private String batchNo;

    @Schema(description = "核对类型：STOCK_COUNT/RESERVED_COUNT")
    private String checkType;

    @Schema(description = "产品编号")
    private Long productId;

    @Schema(description = "仓库编号")
    private Long warehouseId;

    @Schema(description = "处置状态：0待处理 1已确认 2已忽略")
    private Integer status;

}
