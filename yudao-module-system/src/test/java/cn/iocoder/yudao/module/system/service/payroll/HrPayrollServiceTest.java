package cn.iocoder.yudao.module.system.service.payroll;

import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.system.controller.admin.payroll.vo.HrPayrollUpdateReqVO;
import cn.iocoder.yudao.module.system.dal.dataobject.payroll.HrPayrollDO;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.dal.mysql.dept.DeptMapper;
import cn.iocoder.yudao.module.system.dal.mysql.dept.PostMapper;
import cn.iocoder.yudao.module.system.dal.mysql.payroll.HrPayrollMapper;
import cn.iocoder.yudao.module.system.dal.mysql.user.AdminUserMapper;
import cn.iocoder.yudao.module.system.enums.payroll.HrPayrollStatusEnum;
import cn.iocoder.yudao.module.system.service.user.AdminUserService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.PAYROLL_DELETED_NOT_REVIVABLE;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.PAYROLL_STATUS_CHANGED;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.PAYROLL_USER_DISABLED;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** L171/HR-S1：薪酬生成仅启用账号 + 状态流转停用账号拦截 + 条件更新 */
class HrPayrollServiceTest extends BaseMockitoUnitTest {

    @InjectMocks
    private HrPayrollServiceImpl payrollService;

    @Mock
    private HrPayrollMapper payrollMapper;
    @Mock
    private AdminUserMapper userMapper;
    @Mock
    private DeptMapper deptMapper;
    @Mock
    private PostMapper postMapper;
    @Mock
    private AdminUserService userService;

    @Test
    @DisplayName("生成工资表：只取启用账号，不调用全量 getUserListAll")
    void testGenerateMonth_onlyEnabledUsers() {
        AdminUserDO enabled = new AdminUserDO();
        enabled.setId(1L);
        enabled.setStatus(CommonStatusEnum.ENABLE.getStatus());
        enabled.setPostIds(Set.of());
        when(userService.getUserListByStatus(CommonStatusEnum.ENABLE.getStatus())).thenReturn(List.of(enabled));

        payrollService.generateMonth("2026-12");

        verify(userService, never()).getUserListAll();
        verify(payrollMapper, times(1)).insert(any(HrPayrollDO.class));
    }

    @Test
    @DisplayName("L200 软删草稿行：条件复活并刷新金额，保留主键")
    void testGenerateMonth_reviveDeletedDraft() {
        AdminUserDO enabled = new AdminUserDO();
        enabled.setId(1L); enabled.setStatus(CommonStatusEnum.ENABLE.getStatus()); enabled.setPostIds(Set.of());
        when(userService.getUserListByStatus(CommonStatusEnum.ENABLE.getStatus())).thenReturn(List.of(enabled));
        HrPayrollDO deleted = new HrPayrollDO();
        deleted.setId(77L); deleted.setUserId(1L); deleted.setStatus(HrPayrollStatusEnum.DRAFT.getStatus());
        deleted.setDeleted(true);
        when(payrollMapper.selectByMonthAndUserIncludingDeleted(anyLong(), eq("2026-12"), eq(1L))).thenReturn(deleted);
        when(payrollMapper.reviveDeletedDraft(any(HrPayrollDO.class))).thenReturn(1);

        payrollService.generateMonth("2026-12");

        verify(payrollMapper).reviveDeletedDraft(argThat((HrPayrollDO p) -> Long.valueOf(77L).equals(p.getId())
                && HrPayrollStatusEnum.DRAFT.getStatus().equals(p.getStatus())));
    }

    @Test
    @DisplayName("L200 软删已提交行：拒绝复活")
    void testGenerateMonth_deletedSubmittedRejected() {
        AdminUserDO enabled = new AdminUserDO();
        enabled.setId(1L); enabled.setStatus(CommonStatusEnum.ENABLE.getStatus()); enabled.setPostIds(Set.of());
        when(userService.getUserListByStatus(CommonStatusEnum.ENABLE.getStatus())).thenReturn(List.of(enabled));
        HrPayrollDO deleted = new HrPayrollDO();
        deleted.setId(78L); deleted.setUserId(1L);
        deleted.setStatus(HrPayrollStatusEnum.TO_REVIEW.getStatus()); deleted.setDeleted(true);
        when(payrollMapper.selectByMonthAndUserIncludingDeleted(anyLong(), eq("2026-12"), eq(1L))).thenReturn(deleted);

        ServiceException ex = assertThrows(ServiceException.class, () -> payrollService.generateMonth("2026-12"));
        assertEquals(PAYROLL_DELETED_NOT_REVIVABLE.getCode(), ex.getCode());
        verify(payrollMapper, never()).reviveDeletedDraft(any());
    }

    @Test
    @DisplayName("L200 有效行已存在：重复生成幂等跳过，不覆盖")
    void testGenerateMonth_activeRowIdempotent() {
        AdminUserDO enabled = new AdminUserDO();
        enabled.setId(1L); enabled.setStatus(CommonStatusEnum.ENABLE.getStatus()); enabled.setPostIds(Set.of());
        when(userService.getUserListByStatus(CommonStatusEnum.ENABLE.getStatus())).thenReturn(List.of(enabled));
        HrPayrollDO active = new HrPayrollDO();
        active.setId(79L); active.setUserId(1L); active.setStatus(HrPayrollStatusEnum.DRAFT.getStatus());
        active.setDeleted(false);
        when(payrollMapper.selectByMonthAndUserIncludingDeleted(anyLong(), eq("2026-12"), eq(1L))).thenReturn(active);

        payrollService.generateMonth("2026-12");

        verify(payrollMapper, never()).insert(any(HrPayrollDO.class));
        verify(payrollMapper, never()).reviveDeletedDraft(any());
    }

    @Test
    @DisplayName("提交工资表：月份内存在停用账号 → 整月拦截并列出账号")
    void testSubmitMonth_disabledUserBlocked() {
        HrPayrollDO row = new HrPayrollDO();
        row.setId(11L);
        row.setMonth("2026-12");
        row.setUserId(2L);
        row.setStatus(HrPayrollStatusEnum.DRAFT.getStatus());
        when(payrollMapper.selectListByMonthAndStatus("2026-12", null)).thenReturn(List.of(row));
        AdminUserDO disabled = new AdminUserDO();
        disabled.setId(2L);
        disabled.setNickname("离职员工");
        disabled.setStatus(CommonStatusEnum.DISABLE.getStatus());
        when(userService.getUserList(any())).thenReturn(List.of(disabled));

        ServiceException ex = assertThrows(ServiceException.class, () -> payrollService.submitMonth("2026-12"));

        assertEquals(PAYROLL_USER_DISABLED.getCode(), ex.getCode());
        assertTrue(ex.getMessage().contains("离职员工"));
        verify(payrollMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("状态流转：使用带原状态条件的 update，不再逐行 updateById")
    void testTransition_usesConditionalUpdate() {
        HrPayrollDO row = new HrPayrollDO();
        row.setId(12L);
        row.setMonth("2026-12");
        row.setUserId(3L);
        row.setStatus(HrPayrollStatusEnum.DRAFT.getStatus());
        when(payrollMapper.selectListByMonthAndStatus("2026-12", null)).thenReturn(List.of(row));
        when(payrollMapper.selectListByMonthAndStatus("2026-12", HrPayrollStatusEnum.DRAFT.getStatus()))
                .thenReturn(List.of(row));
        AdminUserDO enabled = new AdminUserDO();
        enabled.setId(3L);
        enabled.setStatus(CommonStatusEnum.ENABLE.getStatus());
        when(userService.getUserList(any())).thenReturn(List.of(enabled));
        when(payrollMapper.update(isNull(), any())).thenReturn(1);

        payrollService.submitMonth("2026-12");

        verify(payrollMapper).update(isNull(), any());
        verify(payrollMapper, never()).updateById(any(HrPayrollDO.class));
    }

    @Test
    @DisplayName("L200 编辑草稿：条件更新成功且不写回状态、不用 updateById")
    void testUpdatePayroll_conditionalUpdate() {
        HrPayrollDO row = new HrPayrollDO();
        row.setId(21L);
        row.setMonth("2026-12");
        row.setStatus(HrPayrollStatusEnum.DRAFT.getStatus());
        when(payrollMapper.selectById(21L)).thenReturn(row);
        when(payrollMapper.update(any(HrPayrollDO.class), any())).thenReturn(1);

        HrPayrollUpdateReqVO reqVO = new HrPayrollUpdateReqVO();
        reqVO.setId(21L);
        reqVO.setBaseSalary(new BigDecimal("5000"));
        reqVO.setPostAllowance(BigDecimal.ZERO);
        reqVO.setOvertimePay(BigDecimal.ZERO);
        reqVO.setAttendanceDeduction(BigDecimal.ZERO);
        reqVO.setRemark("TEST-PAYROLL");
        payrollService.updatePayroll(reqVO);

        verify(payrollMapper).update(argThat(update -> update.getId().equals(21L) && update.getStatus() == null), any());
        verify(payrollMapper, never()).updateById(any(HrPayrollDO.class));
    }

    @Test
    @DisplayName("L200 编辑与提交并发：条件更新 0 行 → PAYROLL_STATUS_CHANGED")
    void testUpdatePayroll_statusChanged() {
        HrPayrollDO row = new HrPayrollDO();
        row.setId(22L);
        row.setMonth("2026-12");
        row.setStatus(HrPayrollStatusEnum.DRAFT.getStatus());
        when(payrollMapper.selectById(22L)).thenReturn(row);
        when(payrollMapper.update(any(HrPayrollDO.class), any())).thenReturn(0);

        HrPayrollUpdateReqVO reqVO = new HrPayrollUpdateReqVO();
        reqVO.setId(22L);
        reqVO.setBaseSalary(new BigDecimal("5000"));
        reqVO.setPostAllowance(BigDecimal.ZERO);
        reqVO.setOvertimePay(BigDecimal.ZERO);
        reqVO.setAttendanceDeduction(BigDecimal.ZERO);
        ServiceException ex = assertThrows(ServiceException.class, () -> payrollService.updatePayroll(reqVO));
        assertEquals(PAYROLL_STATUS_CHANGED.getCode(), ex.getCode());
    }
}