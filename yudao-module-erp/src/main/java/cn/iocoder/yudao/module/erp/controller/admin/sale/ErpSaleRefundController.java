package cn.iocoder.yudao.module.erp.controller.admin.sale;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.collection.MapUtils;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.refund.ErpSaleRefundSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleRefundService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertSet;

@Tag(name = "管理后台 - ERP 售后退款单")
@RestController
@RequestMapping("/erp/sale-refund")
@Validated
public class ErpSaleRefundController {

    @Resource
    private ErpSaleRefundService saleRefundService;
    @Resource
    private ErpCustomerService customerService;

    @PostMapping("/create")
    @Operation(summary = "创建售后退款单（待退款）")
    @PreAuthorize("@ss.hasPermission('erp:sale-refund:create')")
    public CommonResult<Long> createSaleRefund(@Valid @RequestBody ErpSaleRefundSaveReqVO createReqVO) {
        return success(saleRefundService.createSaleRefund(createReqVO));
    }

    @PutMapping("/execute")
    @Operation(summary = "执行退款（失败可重试状态同样走此接口重试）")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-refund:execute')")
    public CommonResult<Boolean> executeSaleRefund(@RequestParam("id") Long id) {
        saleRefundService.executeSaleRefund(id);
        return success(true);
    }

    @PutMapping("/cancel")
    @Operation(summary = "取消退款单")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-refund:cancel')")
    public CommonResult<Boolean> cancelSaleRefund(@RequestParam("id") Long id) {
        saleRefundService.cancelSaleRefund(id);
        return success(true);
    }

    @PutMapping("/update-invoice-red-flag")
    @Operation(summary = "设置红冲标记（本期只置标记，不生成红字发票）")
    @Parameter(name = "id", description = "编号", required = true)
    @Parameter(name = "invoiceRedFlag", description = "红冲标记：0无需红冲、1待红冲、2已红冲", required = true)
    @PreAuthorize("@ss.hasPermission('erp:sale-refund:update')")
    public CommonResult<Boolean> updateSaleRefundInvoiceRedFlag(@RequestParam("id") Long id,
                                                                @RequestParam("invoiceRedFlag") Integer invoiceRedFlag) {
        saleRefundService.updateSaleRefundInvoiceRedFlag(id, invoiceRedFlag);
        return success(true);
    }

    @GetMapping("/get")
    @Operation(summary = "获得售后退款单")
    @Parameter(name = "id", description = "编号", required = true, example = "1024")
    @PreAuthorize("@ss.hasPermission('erp:sale-refund:query')")
    public CommonResult<ErpSaleRefundRespVO> getSaleRefund(@RequestParam("id") Long id) {
        ErpSaleRefundDO refund = saleRefundService.getSaleRefund(id);
        if (refund == null) {
            return success(null);
        }
        return success(buildSaleRefundRespVOList(CollUtil.newArrayList(refund)).get(0));
    }

    @GetMapping("/page")
    @Operation(summary = "获得售后退款单分页")
    @PreAuthorize("@ss.hasPermission('erp:sale-refund:query')")
    public CommonResult<PageResult<ErpSaleRefundRespVO>> getSaleRefundPage(@Valid ErpSaleRefundPageReqVO pageReqVO) {
        PageResult<ErpSaleRefundDO> pageResult = saleRefundService.getSaleRefundPage(pageReqVO);
        return success(new PageResult<>(buildSaleRefundRespVOList(pageResult.getList()), pageResult.getTotal()));
    }

    // ==================== 拼接 VO ====================

    private List<ErpSaleRefundRespVO> buildSaleRefundRespVOList(List<ErpSaleRefundDO> list) {
        if (CollUtil.isEmpty(list)) {
            return CollUtil.newArrayList();
        }
        // 批量获取客户名称
        Map<Long, ErpCustomerDO> customerMap = customerService.getCustomerMap(
                convertSet(list, ErpSaleRefundDO::getCustomerId));
        return BeanUtils.toBean(list, ErpSaleRefundRespVO.class, vo ->
                MapUtils.findAndThen(customerMap, vo.getCustomerId(),
                        customer -> vo.setCustomerName(customer.getName())));
    }

}
