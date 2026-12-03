package cn.iocoder.yudao.module.erp.controller.admin.stock;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.controller.admin.stock.vo.recon.ErpStockReconDiffPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.stock.vo.recon.ErpStockReconDisposeReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReconDiffDO;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockReconService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * 管理后台 - ERP 库存对账巡检
 *
 * 只读巡检与差异记录查询；手动触发不会修改任何业务库存数据。
 */
@Tag(name = "管理后台 - ERP 库存对账巡检")
@RestController
@RequestMapping("/erp/stock-recon")
@Validated
public class ErpStockReconController {

    @Resource
    private ErpStockReconService stockReconService;

    @PostMapping("/run")
    @Operation(summary = "手动触发库存对账巡检")
    @PreAuthorize("@ss.hasPermission('erp:stock:query')")
    public CommonResult<ErpStockReconService.ReconSummary> run() {
        return success(stockReconService.runOnce());
    }

    @GetMapping("/page")
    @Operation(summary = "获得库存对账差异分页")
    @PreAuthorize("@ss.hasPermission('erp:stock:query')")
    public CommonResult<PageResult<ErpStockReconDiffDO>> getDiffPage(
            @Valid ErpStockReconDiffPageReqVO reqVO) {
        return success(stockReconService.getDiffPage(reqVO));
    }

    @PutMapping("/disposition")
    @Operation(summary = "处置库存对账差异（只改差异记录，不改库存）")
    @PreAuthorize("@ss.hasPermission('erp:stock-recon:dispose')")
    public CommonResult<Boolean> dispose(@Valid @RequestBody ErpStockReconDisposeReqVO reqVO) {
        stockReconService.dispose(reqVO.getId(), reqVO.getStatus(), reqVO.getRemark());
        return success(true);
    }

}
