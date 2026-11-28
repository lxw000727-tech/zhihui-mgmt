package cn.iocoder.yudao.module.system.dal.dataobject.payroll;

import cn.iocoder.yudao.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 员工薪酬 DO（人事核算 → 财务复核 → 发放）
 */
@TableName("hr_payroll")
@KeySequence("hr_payroll_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class HrPayrollDO extends BaseDO {

    /**
     * 主键
     */
    @TableId
    private Long id;
    /**
     * 工资月份，格式 yyyy-MM
     */
    private String month;
    /**
     * 员工编号
     */
    private Long userId;
    /**
     * 基本工资
     */
    private BigDecimal baseSalary;
    /**
     * 岗位津贴
     */
    private BigDecimal postAllowance;
    /**
     * 加班费
     */
    private BigDecimal overtimePay;
    /**
     * 考勤扣款
     */
    private BigDecimal attendanceDeduction;
    /**
     * 应发工资 = 基本 + 津贴 + 加班 - 考勤扣款
     */
    private BigDecimal grossSalary;
    /**
     * 社保扣款
     */
    private BigDecimal socialInsurance;
    /**
     * 个人所得税
     */
    private BigDecimal incomeTax;
    /**
     * 实发工资
     */
    private BigDecimal netSalary;
    /**
     * 状态：0草稿（人事编辑中） 1待财务复核 2待发放 3已发放
     */
    private Integer status;
    /**
     * 财务复核人
     */
    private Long reviewerId;
    /**
     * 复核时间
     */
    private LocalDateTime reviewTime;
    /**
     * 发放时间
     */
    private LocalDateTime payTime;
    /**
     * 备注
     */
    private String remark;

}
