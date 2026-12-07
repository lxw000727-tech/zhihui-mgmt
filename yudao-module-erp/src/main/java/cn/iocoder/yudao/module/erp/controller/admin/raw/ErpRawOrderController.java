package cn.iocoder.yudao.module.erp.controller.admin.raw;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.erp.controller.admin.raw.vo.order.*;
import cn.iocoder.yudao.module.erp.service.raw.ErpRawOrderService;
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

/**
 * ERP 原始订单（C2）
 *
 * 原始单定位：留痕与需求凭证，不是第二套订单系统；正式净需求仍只吃已审核系统订单。
 *
 * @author 智慧管理平台
 */
@Tag(name = "管理后台 - ERP 原始订单")
@RestController
@RequestMapping("/erp/raw-order")
@Validated
public class ErpRawOrderController {

    @Resource
    private ErpRawOrderService rawOrderService;

    @PostMapping("/receive")
    @Operation(summary = "接收原始订单（生成新版本快照）")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:create')")
    public CommonResult<Long> receiveRawOrder(@Valid @RequestBody ErpRawOrderSaveReqVO reqVO) {
        return success(rawOrderService.receiveRawOrder(reqVO));
    }

    @PutMapping("/revise")
    @Operation(summary = "受控修正未转原始订单（生成新版本快照）")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:update')")
    public CommonResult<Long> reviseRawOrder(@Valid @RequestBody ErpRawOrderSaveReqVO reqVO) {
        return success(rawOrderService.reviseRawOrder(reqVO));
    }

    @GetMapping("/get")
    @Operation(summary = "获得原始订单（含行已转量/已生成系统单数）")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:raw-order:query')")
    public CommonResult<ErpRawOrderRespVO> getRawOrder(@RequestParam("id") Long id) {
        return success(rawOrderService.getRawOrder(id));
    }

    @GetMapping("/page")
    @Operation(summary = "获得原始订单分页")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:query')")
    public CommonResult<PageResult<ErpRawOrderRespVO>> getRawOrderPage(@Valid ErpRawOrderPageReqVO pageReqVO) {
        return success(rawOrderService.getRawOrderPage(pageReqVO));
    }

    @GetMapping("/overdue")
    @Operation(summary = "超期未转清单")
    @Parameter(name = "days", description = "超过天数，默认 7")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:query')")
    public CommonResult<PageResult<ErpRawOrderRespVO>> getOverdueRawOrderPage(
            @RequestParam(value = "days", required = false, defaultValue = "7") Integer days,
            @Valid PageParam pageParam) {
        return success(rawOrderService.getOverdueRawOrderPage(days, pageParam));
    }

    @PostMapping("/convert")
    @Operation(summary = "行级转换生成销售订单（拆转 1:N、幂等键、守恒/缺价/客户冻结校验）")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:convert')")
    public CommonResult<Long> convertRawOrder(@Valid @RequestBody ErpRawOrderConvertReqVO reqVO) {
        return success(rawOrderService.convertRawOrder(reqVO));
    }

    @PutMapping("/close")
    @Operation(summary = "关闭原始订单（剩余不再转，返回未执行系统单提示）")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:raw-order:close')")
    public CommonResult<ErpRawOrderCloseRespVO> closeRawOrder(@RequestParam("id") Long id) {
        return success(rawOrderService.closeRawOrder(id));
    }

    @PutMapping("/void")
    @Operation(summary = "作废原始订单（仅未发生有效转换，需原因与销售经理权限）")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:void')")
    public CommonResult<Boolean> voidRawOrder(@Valid @RequestBody ErpRawOrderVoidReqVO reqVO) {
        rawOrderService.voidRawOrder(reqVO.getId(), reqVO.getReason());
        return success(true);
    }

    @PutMapping("/open")
    @Operation(summary = "重新打开原始订单（审计留痕）")
    @Parameter(name = "id", description = "编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:raw-order:open')")
    public CommonResult<Boolean> reopenRawOrder(@RequestParam("id") Long id) {
        rawOrderService.reopenRawOrder(id);
        return success(true);
    }

    @GetMapping("/version-list")
    @Operation(summary = "同一客户单号的版本快照列表")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:query')")
    public CommonResult<List<ErpRawOrderRespVO>> getVersionList(@RequestParam("customerId") Long customerId,
                                                                @RequestParam("customerNo") String customerNo,
                                                                @RequestParam("docType") Integer docType) {
        return success(rawOrderService.getVersionList(customerId, customerNo, docType));
    }

    @GetMapping("/version-diff")
    @Operation(summary = "两个版本快照的差异（类型/原值/新值/来源）")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:query')")
    public CommonResult<ErpRawOrderVersionDiffRespVO> getVersionDiff(@RequestParam("oldId") Long oldId,
                                                                    @RequestParam("newId") Long newId) {
        return success(rawOrderService.getVersionDiff(oldId, newId));
    }

    @GetMapping("/trace-by-sale-order")
    @Operation(summary = "系统单反向追溯原始单/原始行")
    @Parameter(name = "saleOrderId", description = "销售订单编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:raw-order:query')")
    public CommonResult<List<Map<String, Object>>> getTraceBySaleOrderId(@RequestParam("saleOrderId") Long saleOrderId) {
        return success(rawOrderService.getTraceBySaleOrderId(saleOrderId));
    }

    @PostMapping("/reverse-by-sale-order")
    @Operation(summary = "系统单作废/减量：生成反向映射回退余量")
    @Parameter(name = "saleOrderId", description = "销售订单编号", required = true)
    @PreAuthorize("@ss.hasPermission('erp:raw-order:update')")
    public CommonResult<Boolean> reverseBySaleOrderId(@RequestParam("saleOrderId") Long saleOrderId,
                                                      @RequestParam(value = "reason", required = false) String reason) {
        rawOrderService.reverseBySaleOrderId(saleOrderId, reason);
        return success(true);
    }

    @GetMapping("/match-suggestions")
    @Operation(summary = "客户料号匹配建议（归一化结果仅辅助，须人工确认）")
    @PreAuthorize("@ss.hasPermission('erp:raw-order:query')")
    public CommonResult<List<ErpRawOrderMatchSuggestionRespVO>> getMatchSuggestions(
            @RequestParam("customerId") Long customerId,
            @RequestParam("customerItemCode") String customerItemCode) {
        return success(rawOrderService.getMatchSuggestions(customerId, customerItemCode));
    }

}