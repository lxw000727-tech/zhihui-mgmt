package cn.iocoder.yudao.module.system.dal.mysql.payroll;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.system.dal.dataobject.payroll.HrPayrollDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Collection;

/**
 * 员工薪酬 Mapper
 */
@Mapper
public interface HrPayrollMapper extends BaseMapperX<HrPayrollDO> {


    /**
     * L200：包含逻辑删除行查询（唯一键复活前置）。
     */
    @Select("SELECT * FROM hr_payroll WHERE tenant_id = #{tenantId} AND `month` = #{month} " +
            "AND user_id = #{userId} LIMIT 1")
    HrPayrollDO selectByMonthAndUserIncludingDeleted(@Param("tenantId") Long tenantId,
                                                     @Param("month") String month,
                                                     @Param("userId") Long userId);

    /**
     * L200：复活软删草稿行（仅 deleted=1 且 status=0），保留主键并刷新金额/状态。
     */
    @Update("UPDATE hr_payroll SET deleted = 0, base_salary = #{p.baseSalary}, post_allowance = #{p.postAllowance}, " +
            "overtime_pay = #{p.overtimePay}, attendance_deduction = #{p.attendanceDeduction}, " +
            "gross_salary = #{p.grossSalary}, social_insurance = #{p.socialInsurance}, income_tax = #{p.incomeTax}, " +
            "net_salary = #{p.netSalary}, status = 0, remark = #{p.remark}, updater = 'system', update_time = NOW() " +
            "WHERE id = #{p.id} AND deleted = 1 AND status = 0")
    int reviveDeletedDraft(@Param("p") HrPayrollDO payroll);

    default PageResult<HrPayrollDO> selectPageByMonth(PageParam pageParam, String month,
                                                      Collection<Long> userIds, Integer status) {
        return selectPage(pageParam, new LambdaQueryWrapperX<HrPayrollDO>()
                .eq(HrPayrollDO::getMonth, month)
                .inIfPresent(HrPayrollDO::getUserId, userIds)
                .eqIfPresent(HrPayrollDO::getStatus, status)
                .orderByAsc(HrPayrollDO::getUserId));
    }

    default Long selectCountByMonthAndStatus(String month, Integer status) {
        return selectCount(new LambdaQueryWrapperX<HrPayrollDO>()
                .eq(HrPayrollDO::getMonth, month)
                .eqIfPresent(HrPayrollDO::getStatus, status));
    }

    default java.util.List<HrPayrollDO> selectListByMonthAndStatus(String month, Integer status) {
        return selectList(new LambdaQueryWrapperX<HrPayrollDO>()
                .eq(HrPayrollDO::getMonth, month)
                .eqIfPresent(HrPayrollDO::getStatus, status));
    }

}
