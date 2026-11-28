package cn.iocoder.yudao.module.system.controller.admin.payroll.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 员工薪酬编辑 Request VO（仅草稿状态）
 */
@Schema(description = "管理后台 - 员工薪酬编辑 Request VO")
@Data
public class HrPayrollUpdateReqVO {

    @Schema(description = "薪酬记录编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "薪酬记录编号不能为空")
    private Long id;

    @NotNull(message = "基本工资不能为空")
    @DecimalMin(value = "0", message = "基本工资不能为负数")
    private BigDecimal baseSalary;

    @NotNull(message = "岗位津贴不能为空")
    @DecimalMin(value = "0", message = "岗位津贴不能为负数")
    private BigDecimal postAllowance;

    @NotNull(message = "加班费不能为空")
    @DecimalMin(value = "0", message = "加班费不能为负数")
    private BigDecimal overtimePay;

    @NotNull(message = "考勤扣款不能为空")
    @DecimalMin(value = "0", message = "考勤扣款不能为负数")
    private BigDecimal attendanceDeduction;

    @Schema(description = "备注")
    private String remark;

}
