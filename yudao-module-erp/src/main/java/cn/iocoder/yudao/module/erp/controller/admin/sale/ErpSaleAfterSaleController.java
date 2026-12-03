package cn.iocoder.yudao.module.erp.controller.admin.sale;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale.ErpSaleAfterSaleCreateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale.ErpSaleAfterSalePageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.aftersale.ErpSaleAfterSaleUpdateStatusReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleAfterSaleDO;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleAfterSaleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - ERP 售后/索赔记录")
@RestController
@RequestMapping("/erp/sale-after-sale")
@Validated
public class ErpSaleAfterSaleController {

    @Resource
    private ErpSaleAfterSaleService afterSaleService;

    @PostMapping("/create")
    @Operation(summary = "创建售后/索赔记录（只记录，不触发库存/资金）")
    @PreAuthorize("@ss.hasPermission('erp:sale-after-sale:create')")
    public CommonResult<Long> create(@Valid @RequestBody ErpSaleAfterSaleCreateReqVO reqVO) {
        return success(afterSaleService.create(reqVO));
    }

    @GetMapping("/page")
    @Operation(summary = "售后记录分页（按订单/客户/状态）")
    @PreAuthorize("@ss.hasPermission('erp:sale-after-sale:query')")
    public CommonResult<PageResult<ErpSaleAfterSaleDO>> page(@Valid ErpSaleAfterSalePageReqVO reqVO) {
        return success(afterSaleService.getPage(reqVO));
    }

    @PutMapping("/update-status")
    @Operation(summary = "售后记录状态流转：待处理→处理中→已关闭")
    @PreAuthorize("@ss.hasPermission('erp:sale-after-sale:update')")
    public CommonResult<Boolean> updateStatus(@Valid @RequestBody ErpSaleAfterSaleUpdateStatusReqVO reqVO) {
        afterSaleService.updateStatus(reqVO.getId(), reqVO.getStatus(), reqVO.getResult());
        return success(true);
    }
}
