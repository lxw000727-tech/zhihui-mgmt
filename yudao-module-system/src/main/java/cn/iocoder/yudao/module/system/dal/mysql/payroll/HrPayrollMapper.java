package cn.iocoder.yudao.module.system.dal.mysql.payroll;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.system.dal.dataobject.payroll.HrPayrollDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;

/**
 * 员工薪酬 Mapper
 */
@Mapper
public interface HrPayrollMapper extends BaseMapperX<HrPayrollDO> {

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
