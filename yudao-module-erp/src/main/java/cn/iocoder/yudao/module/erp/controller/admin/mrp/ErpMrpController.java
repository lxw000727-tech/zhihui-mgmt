package cn.iocoder.yudao.module.erp.controller.admin.mrp;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertPurchaseReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertPurchaseRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertWorkOrderReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.convert.ErpMrpConvertWorkOrderRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpGenerateReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpGenerateRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpRunPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.run.ErpMrpRunRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionRespVO;
import cn.iocoder.yudao.module.erp.controller.admin.mrp.vo.suggestion.ErpMrpSuggestionUpdateCountReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpRunDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpSuggestionDO;
import cn.iocoder.yudao.module.erp.service.mrp.ErpMrpService;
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
 * 管理后台 - ERP MRP 运算
 *
 * 说明：MRP 建议转正式单（请购 → 采购订单草稿、工单建议 → MES 工单）在下一阶段提供。
 *
 * @author 智慧管理平台
 */
@Tag(name = "管理后台 - ERP MRP 运算")
@RestController
@RequestMapping("/erp/mrp")
@Validated
public class ErpMrpController {

    @Resource
    private ErpMrpService mrpService;

    @PostMapping("/run/generate")
    @Operation(summary = "执行 MRP 运算并生成建议", description = "同步执行：归集毛需求 → BOM 展开 → 净需求 → 落建议")
    @PreAuthorize("@ss.hasPermission('erp:mrp:generate')")
    public CommonResult<ErpMrpGenerateRespVO> generateRun(@RequestBody @Valid ErpMrpGenerateReqVO reqVO) {
        return success(mrpService.generate(reqVO));
    }

    @GetMapping("/run/page")
    @Operation(summary = "获得 MRP 运算批次分页")
    @PreAuthorize("@ss.hasPermission('erp:mrp:query')")
    public CommonResult<PageResult<ErpMrpRunRespVO>> getRunPage(@Valid ErpMrpRunPageReqVO pageReqVO) {
        PageResult<ErpMrpRunDO> pageResult = mrpService.getRunPage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, ErpMrpRunRespVO.class));
    }

    @GetMapping("/run/get")
    @Operation(summary = "获得 MRP 运算批次")
    @Parameter(name = "id", description = "编号", required = true, example = "1")
    @PreAuthorize("@ss.hasPermission('erp:mrp:query')")
    public CommonResult<ErpMrpRunRespVO> getRun(@RequestParam("id") Long id) {
        return success(BeanUtils.toBean(mrpService.getRun(id), ErpMrpRunRespVO.class));
    }

    @GetMapping("/suggestion/page")
    @Operation(summary = "获得 MRP 建议分页")
    @PreAuthorize("@ss.hasPermission('erp:mrp:query')")
    public CommonResult<PageResult<ErpMrpSuggestionRespVO>> getSuggestionPage(
            @Valid ErpMrpSuggestionPageReqVO pageReqVO) {
        PageResult<ErpMrpSuggestionDO> pageResult = mrpService.getSuggestionPage(pageReqVO);
        return success(BeanUtils.toBean(pageResult, ErpMrpSuggestionRespVO.class));
    }

    @GetMapping("/suggestion/get")
    @Operation(summary = "获得 MRP 建议")
    @Parameter(name = "id", description = "编号", required = true, example = "1")
    @PreAuthorize("@ss.hasPermission('erp:mrp:query')")
    public CommonResult<ErpMrpSuggestionRespVO> getSuggestion(@RequestParam("id") Long id) {
        return success(BeanUtils.toBean(mrpService.getSuggestion(id), ErpMrpSuggestionRespVO.class));
    }

    @PutMapping("/suggestion/update-count")
    @Operation(summary = "修改建议量", description = "仅待确认状态可改")
    @PreAuthorize("@ss.hasPermission('erp:mrp:update')")
    public CommonResult<Boolean> updateSuggestionCount(@RequestBody @Valid ErpMrpSuggestionUpdateCountReqVO reqVO) {
        mrpService.updateSuggestionCount(reqVO);
        return success(true);
    }

    @PostMapping("/suggestion/convert-purchase")
    @Operation(summary = "请购建议转采购订单草稿",
            description = "走既有采购订单建单路径，生成未审核草稿；供应商由调用方指定，不做默认")
    @PreAuthorize("@ss.hasPermission('erp:mrp:convert')")
    public CommonResult<ErpMrpConvertPurchaseRespVO> convertToPurchaseOrder(
            @RequestBody @Valid ErpMrpConvertPurchaseReqVO reqVO) {
        return success(mrpService.convertToPurchaseOrder(reqVO));
    }

    @PostMapping("/suggestion/convert-work-order")
    @Operation(summary = "工单建议转生产工单",
            description = "复用 MES 既有销售订单下推桥接入口（剩余量口径 + 防超推）；来源订单须在该建议需求来源中")
    @PreAuthorize("@ss.hasPermission('erp:mrp:convert')")
    public CommonResult<ErpMrpConvertWorkOrderRespVO> convertToWorkOrder(
            @RequestBody @Valid ErpMrpConvertWorkOrderReqVO reqVO) {
        return success(mrpService.convertToWorkOrder(reqVO));
    }

    @PutMapping("/suggestion/void")
    @Operation(summary = "作废建议", description = "仅待确认状态可作废")
    @Parameter(name = "id", description = "编号", required = true, example = "1")
    @PreAuthorize("@ss.hasPermission('erp:mrp:update')")
    public CommonResult<Boolean> voidSuggestion(@RequestParam("id") Long id) {
        mrpService.voidSuggestion(id);
        return success(true);
    }

}
