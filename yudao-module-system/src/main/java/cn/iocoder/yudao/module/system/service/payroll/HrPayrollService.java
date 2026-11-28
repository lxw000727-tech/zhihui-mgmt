package cn.iocoder.yudao.module.system.service.payroll;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.system.controller.admin.payroll.vo.HrPayrollPageRespVO;
import cn.iocoder.yudao.module.system.controller.admin.payroll.vo.HrPayrollUpdateReqVO;

import java.util.List;
import java.util.Map;

/**
 * 员工薪酬 Service 接口（人事核算 → 财务复核 → 发放）
 */
public interface HrPayrollService {

    /**
     * 分页查询某月工资表
     *
     * @param month  月份 yyyy-MM
     * @param status 状态（可空）
     */
    PageResult<HrPayrollPageRespVO> getPayrollPage(PageParam pageParam, String month, Integer status);

    /**
     * 生成某月工资表草稿（按全部在职员工，幂等：已有数据则报错）
     */
    void generateMonth(String month);

    /**
     * 编辑草稿工资项（仅状态=草稿可编辑），自动重算应发/实发
     */
    void updatePayroll(HrPayrollUpdateReqVO reqVO);

    /**
     * 提交核算：整月 草稿 → 待财务复核（人事）
     */
    void submitMonth(String month);

    /**
     * 财务复核：整月 待复核 → 待发放（pass=false 驳回回草稿）
     */
    void reviewMonth(String month, boolean pass);

    /**
     * 财务发放：整月 待发放 → 已发放
     */
    void payMonth(String month);

    /**
     * 某月各状态数量汇总
     */
    Map<String, Long> getMonthStatusSummary(String month);

}
