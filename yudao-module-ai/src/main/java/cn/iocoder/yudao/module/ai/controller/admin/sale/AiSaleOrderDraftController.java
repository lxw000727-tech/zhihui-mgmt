package cn.iocoder.yudao.module.ai.controller.admin.sale;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftCreateReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftPageReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftPageRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.sale.vo.AiSaleOrderDraftSubmitReqVO;
import cn.iocoder.yudao.module.ai.service.sale.AiSaleOrderDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

/**
 * AI 起草销售订单（后端能力）。
 */
@Tag(name = "管理后台 - AI 起草销售订单")
@RestController
@RequestMapping("/ai/sale-order/draft")
@Validated
public class AiSaleOrderDraftController {

    @Resource
    private AiSaleOrderDraftService draftService;

    @PostMapping("/create")
    @Operation(summary = "AI 起草销售订单草稿")
    public CommonResult<AiSaleOrderDraftRespVO> createDraft(@Valid @RequestBody AiSaleOrderDraftCreateReqVO reqVO) {
        return success(draftService.createDraft(reqVO, getLoginUserId()));
    }

    @GetMapping("/get")
    @Operation(summary = "查询 AI 销售订单草稿")
    @Parameter(name = "id", description = "草稿编号", required = true)
    public CommonResult<AiSaleOrderDraftRespVO> getDraft(@RequestParam("id") Long id) {
        return success(draftService.getDraft(id, getLoginUserId()));
    }

    @GetMapping("/page")
    @Operation(summary = "AI 销售订单草稿分页（普通用户仅本人，super_admin 全部）")
    public CommonResult<PageResult<AiSaleOrderDraftPageRespVO>> getDraftPage(@Valid AiSaleOrderDraftPageReqVO reqVO) {
        return success(draftService.getDraftPage(reqVO, getLoginUserId()));
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除未提交的 AI 销售订单草稿")
    @Parameter(name = "id", description = "草稿编号", required = true)
    public CommonResult<Boolean> deleteDraft(@RequestParam("id") Long id) {
        draftService.deleteDraft(id, getLoginUserId());
        return success(true);
    }

    @PostMapping("/submit")
    @Operation(summary = "提交 AI 销售订单草稿（复用手工建单校验与权限）")
    @PreAuthorize("@ss.hasPermission('erp:sale-order:create')")
    public CommonResult<AiSaleOrderDraftRespVO.SubmitResult> submitDraft(
            @Valid @RequestBody AiSaleOrderDraftSubmitReqVO reqVO) {
        return success(draftService.submitDraft(reqVO, getLoginUserId()));
    }
}