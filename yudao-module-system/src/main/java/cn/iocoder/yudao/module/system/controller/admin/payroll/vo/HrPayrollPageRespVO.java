package cn.iocoder.yudao.module.system.controller.admin.payroll.vo;

import cn.iocoder.yudao.module.system.framework.sensitive.SensitiveAmount;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 员工薪酬分页行 Response VO
 */
@Schema(description = "管理后台 - 员工薪酬分页行 Response VO")
@Data
public class HrPayrollPageRespVO {

    private Long id;

    @Schema(description = "工资月份", example = "2026-10")
    private String month;

    @Schema(description = "员工编号")
    private Long userId;

    @Schema(description = "姓名", example = "陈国强")
    private String nickname;

    @Schema(description = "部门", example = "质检部")
    private String deptName;

    @Schema(description = "职务", example = "部门经理")
    private String postName;

    @SensitiveAmount(SensitiveAmount.SensitiveType.SALARY)
    private BigDecimal baseSalary;
    @SensitiveAmount(SensitiveAmount.SensitiveType.SALARY)
    private BigDecimal postAllowance;
    @SensitiveAmount(SensitiveAmount.SensitiveType.SALARY)
    private BigDecimal overtimePay;
    @SensitiveAmount(SensitiveAmount.SensitiveType.SALARY)
    private BigDecimal attendanceDeduction;
    @SensitiveAmount(SensitiveAmount.SensitiveType.SALARY)
    private BigDecimal grossSalary;
    @SensitiveAmount(SensitiveAmount.SensitiveType.SALARY)
    private BigDecimal socialInsurance;
    @SensitiveAmount(SensitiveAmount.SensitiveType.SALARY)
    private BigDecimal incomeTax;
    @SensitiveAmount(SensitiveAmount.SensitiveType.SALARY)
    private BigDecimal netSalary;

    @Schema(description = "状态：0草稿 1待财务复核 2待发放 3已发放")
    private Integer status;

    private LocalDateTime payTime;

    private String remark;

}
