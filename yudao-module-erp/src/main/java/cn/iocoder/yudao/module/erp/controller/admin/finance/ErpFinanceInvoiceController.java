package cn.iocoder.yudao.module.erp.controller.admin.finance;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoicePageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceRedReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.finance.vo.invoice.ErpFinanceInvoiceSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceInvoiceDO;
import cn.iocoder.yudao.module.erp.service.finance.ErpFinanceInvoiceService;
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
 * 管理后台 - ERP 开票管理
 *
 * @author 智慧管理平台
 */
@Tag(name = "管理后台 - ERP 开票管理")
@RestController
@RequestMapping("/erp/finance-invoice")
@Validated
public class ErpFinanceInvoiceController {

    @Resource
    private ErpFinanceInvoiceService invoiceService;

    @PostMapping("/create-blue")
    @Operation(summary = "登记蓝字发票", description = "销项关联销售出库、进项关联采购入库；累计含本张不得超单据金额")
    @PreAuthorize("@ss.hasPermission('erp:finance-invoice:create')")
    public CommonResult<Long> createBlueInvoice(@RequestBody @Valid ErpFinanceInvoiceSaveReqVO reqVO) {
        return success(invoiceService.createBlueInvoice(reqVO));
    }

    @PostMapping("/create-red")
    @Operation(summary = "登记红字发票", description = "必须关联原蓝字发票与退款成功的退款单；红冲不超原票余额")
    @PreAuthorize("@ss.hasPermission('erp:finance-invoice:create')")
    public CommonResult<Long> createRedInvoice(@RequestBody @Valid ErpFinanceInvoiceRedReqVO reqVO) {
        return success(invoiceService.createRedInvoice(reqVO));
    }

    @PutMapping("/void")
    @Operation(summary = "作废发票", description = "标记作废，不物理删除；作废后重算单据已开票金额")
    @Parameter(name = "id", description = "编号", required = true, example = "1")
    @PreAuthorize("@ss.hasPermission('erp:finance-invoice:update')")
    public CommonResult<Boolean> voidInvoice(@RequestParam("id") Long id) {
        invoiceService.voidInvoice(id);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "获得发票")
    @Parameter(name = "id", description = "编号", required = true, example = "1")
    @PreAuthorize("@ss.hasPermission('erp:finance-invoice:query')")
    public CommonResult<ErpFinanceInvoiceRespVO> getInvoice(@RequestParam("id") Long id) {
        return success(BeanUtils.toBean(invoiceService.getInvoice(id), ErpFinanceInvoiceRespVO.class));
    }

    @GetMapping("/page")
    @Operation(summary = "获得发票分页")
    @PreAuthorize("@ss.hasPermission('erp:finance-invoice:query')")
    public CommonResult<PageResult<ErpFinanceInvoiceRespVO>> getInvoicePage(
            @Valid ErpFinanceInvoicePageReqVO pageReqVO) {
        PageResult<ErpFinanceInvoiceDO> pageResult = invoiceService.getInvoicePage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, ErpFinanceInvoiceRespVO.class));
    }

}
