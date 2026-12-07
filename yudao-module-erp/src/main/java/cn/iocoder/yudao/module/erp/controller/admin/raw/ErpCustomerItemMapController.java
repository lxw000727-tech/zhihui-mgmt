package cn.iocoder.yudao.module.erp.controller.admin.raw;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.customeritem.ErpCustomerItemMapSaveReqVO;
import cn.iocoder.yudao.module.erp.service.raw.ErpRawOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * ERP 客户物料对照（C2 独立多对多主数据）
 *
 * @author 智慧管理平台
 */
@Tag(name = "管理后台 - ERP 客户物料对照")
@RestController
@RequestMapping("/erp/customer-item-map")
@Validated
public class ErpCustomerItemMapController {

    @Resource
    private ErpRawOrderService rawOrderService;

    @PostMapping("/create")
    @Operation(summary = "创建客户物料对照")
    @PreAuthorize("@ss.hasPermission('erp:customer-item-map:create')")
    public CommonResult<Long> create(@Valid @RequestBody ErpCustomerItemMapSaveReqVO reqVO) {
        return success(rawOrderService.createCustomerItemMap(reqVO));
    }

    @PutMapping("/update")
    @Operation(summary = "修改客户物料对照")
    @PreAuthorize("@ss.hasPermission('erp:customer-item-map:update')")
    public CommonResult<Boolean> update(@Valid @RequestBody ErpCustomerItemMapSaveReqVO reqVO) {
        rawOrderService.updateCustomerItemMap(reqVO);
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除客户物料对照")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:customer-item-map:delete')")
    public CommonResult<Boolean> delete(@RequestParam("id") Long id) {
        rawOrderService.deleteCustomerItemMap(id);
        return success(true);
    }

    @GetMapping("/page")
    @Operation(summary = "获得客户物料对照分页")
    @PreAuthorize("@ss.hasPermission('erp:customer-item-map:query')")
    public CommonResult<PageResult<ErpCustomerItemMapRespVO>> page(@Valid ErpCustomerItemMapPageReqVO pageReqVO) {
        return success(rawOrderService.getCustomerItemMapPage(pageReqVO));
    }

}