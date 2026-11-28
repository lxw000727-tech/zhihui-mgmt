package cn.iocoder.yudao.module.system.controller.admin.payroll;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.system.controller.admin.payroll.vo.HrPayrollPageRespVO;
import cn.iocoder.yudao.module.system.controller.admin.payroll.vo.HrPayrollUpdateReqVO;
import cn.iocoder.yudao.module.system.service.payroll.HrPayrollService;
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
 * 员工薪酬管理（人事核算 → 财务复核 → 发放）
 *
 * 权限边界：仅人事管理员（编辑/提交）、财务管理员（复核/发放）、总经理（查看）。
 * 工资属公司最高敏感数据，任何页面与接口都不对其他角色开放。
 */
@Tag(name = "管理后台 - 员工薪酬")
@RestController
@RequestMapping("/system/hr-payroll")
@Validated
public class HrPayrollController {

    @Resource
    private HrPayrollService payrollService;

    @GetMapping("/page")
    @Operation(summary = "分页查询某月工资表")
    @Parameter(name = "month", description = "月份 yyyy-MM", required = true, example = "2026-10")
    @PreAuthorize("@ss.hasPermission('system:hr-payroll:query')")
    public CommonResult<PageResult<HrPayrollPageRespVO>> getPayrollPage(
            @RequestParam("month") String month,
            @RequestParam(value = "status", required = false) Integer status) {
        PageParam pageParam = new PageParam();
        pageParam.setPageSize(500);
        PageResult<HrPayrollPageRespVO> page = payrollService.getPayrollPage(pageParam, month, status);
        return success(page);
    }

    @PostMapping("/generate-month")
    @Operation(summary = "生成某月工资表草稿（人事，幂等）")
    @Parameter(name = "month", description = "月份 yyyy-MM", required = true, example = "2026-11")
    @PreAuthorize("@ss.hasPermission('system:hr-payroll:create')")
    public CommonResult<Boolean> generateMonth(@RequestParam("month") String month) {
        payrollService.generateMonth(month);
        return success(true);
    }

    @PutMapping("/update")
    @Operation(summary = "编辑草稿工资项（人事）")
    @PreAuthorize("@ss.hasPermission('system:hr-payroll:update')")
    public CommonResult<Boolean> updatePayroll(@Valid @RequestBody HrPayrollUpdateReqVO reqVO) {
        payrollService.updatePayroll(reqVO);
        return success(true);
    }

    @PutMapping("/submit")
    @Operation(summary = "提交核算：整月草稿 → 待财务复核（人事）")
    @Parameter(name = "month", description = "月份 yyyy-MM", required = true)
    @PreAuthorize("@ss.hasPermission('system:hr-payroll:update')")
    public CommonResult<Boolean> submitMonth(@RequestParam("month") String month) {
        payrollService.submitMonth(month);
        return success(true);
    }

    @PutMapping("/review")
    @Operation(summary = "财务复核：通过 → 待发放 / 驳回 → 草稿")
    @PreAuthorize("@ss.hasPermission('system:hr-payroll:review')")
    public CommonResult<Boolean> reviewMonth(@RequestParam("month") String month,
                                             @RequestParam("pass") boolean pass) {
        payrollService.reviewMonth(month, pass);
        return success(true);
    }

    @PutMapping("/pay")
    @Operation(summary = "财务确认发放：待发放 → 已发放（仅总经理）")
    @Parameter(name = "month", description = "月份 yyyy-MM", required = true)
    @PreAuthorize("@ss.hasPermission('system:hr-payroll:pay')")
    public CommonResult<Boolean> payMonth(@RequestParam("month") String month) {
        payrollService.payMonth(month);
        return success(true);
    }

    @GetMapping("/status-summary")
    @Operation(summary = "某月各状态数量汇总")
    @Parameter(name = "month", description = "月份 yyyy-MM", required = true)
    @PreAuthorize("@ss.hasPermission('system:hr-payroll:query')")
    public CommonResult<Map<String, Long>> getMonthStatusSummary(@RequestParam("month") String month) {
        return success(payrollService.getMonthStatusSummary(month));
    }

}
