package cn.iocoder.yudao.module.ai.service.chat;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 阶段四：AiSensitiveGuard 敏感口径矩阵单测（零密钥，纯规则）
 */
class AiSensitiveGuardTest extends BaseMockitoUnitTest {

    @InjectMocks
    private AiSensitiveGuard guard;

    @Mock
    private AdminUserApi adminUserApi;
    @Mock
    private DeptApi deptApi;
    @Mock
    private PermissionApi permissionApi;

    @Test
    @DisplayName("金额汇总：销售部提问 → 拦截（仅财务部/总经理）")
    void testAmountBlockedForSales() {
        mockUser(9506L, 20003L, "销售部", "张伟");

        AiSensitiveGuard.SensitiveNotice notice = guard.check("公司本月销售额是多少", 9506L);

        assertNotNull(notice);
        assertEquals("AMOUNT", notice.category());
    }

    @Test
    @DisplayName("金额汇总：财务经理角色提问 → 放行")
    void testAmountAllowedForFinance() {
        mockUser(9510L, 20022L, "财务部", "财务甲");
        when(permissionApi.hasAnyRoles(9510L, "fin_manager")).thenReturn(true);

        assertNull(guard.check("库存总金额是多少", 9510L));
    }

    @Test
    @DisplayName("金额汇总：同部门财务会计（fin_accountant）→ 仍拒绝（职责分离）")
    void testAmountBlockedForFinanceAccountant() {
        mockUser(9527L, 20022L, "财务部", "林静");

        AiSensitiveGuard.SensitiveNotice notice = guard.check("库存总金额是多少", 9527L);

        assertNotNull(notice);
        assertEquals("AMOUNT", notice.category());
    }

    @Test
    @DisplayName("薪酬：总经理角色 → 全口径放行")
    void testSalaryAllowedForGM() {
        mockUser(9500L, 20024L, "信息部", "管理员");
        when(permissionApi.hasAnyRoles(eq(9500L), any(String[].class))).thenReturn(true);

        assertNull(guard.check("员工工资明细", 9500L));
    }

    @Test
    @DisplayName("薪酬：仓储部提问 → 拦截；人力资源部 → 放行")
    void testSalaryDeptScope() {
        mockUser(9507L, 20005L, "仓储部", "仓管");
        AiSensitiveGuard.SensitiveNotice denied = guard.check("本月工资", 9507L);
        assertNotNull(denied);
        assertEquals("SALARY", denied.category());

        mockUser(9511L, 20011L, "人力资源部", "人事");
        assertNull(guard.check("本月工资", 9511L));
    }

    @Test
    @DisplayName("价格：销售部/采购部提问 → 放行（价格归属业务部门）")
    void testPriceAllowedForBusinessDept() {
        mockUser(9506L, 20003L, "销售部", "张伟");
        assertNull(guard.check("这个产品单价多少", 9506L));

        mockUser(9512L, 20012L, "采购部", "采购甲");
        assertNull(guard.check("采购价是多少", 9512L));
    }

    @Test
    @DisplayName("价格：仓储部提问 → 拦截")
    void testPriceBlockedForWarehouse() {
        mockUser(9507L, 20005L, "仓储部", "仓管");

        AiSensitiveGuard.SensitiveNotice notice = guard.check("成交价是多少", 9507L);

        assertNotNull(notice);
        assertEquals("PRICE", notice.category());
    }

    @Test
    @DisplayName("DFA 归一化：全角/空格/零宽分隔符绕过仍被拦截")
    void testNormalizationBypass() {
        mockUser(9506L, 20003L, "销售部", "张伟");
        assertNotNull(guard.check("利　润是多少", 9506L));
        assertNotNull(guard.check("利 润 是多少", 9506L));
        assertNotNull(guard.check("利​润是多少", 9506L));
    }

    @Test
    @DisplayName("非敏感问题：不触达用户/部门接口")
    void testNonSensitiveSkipsLookups() {
        assertNull(guard.check("今天天气怎么样", 9506L));
        verifyNoInteractions(adminUserApi, deptApi, permissionApi);
    }

    // ==================== 夹具 ====================

    private void mockUser(Long userId, Long deptId, String deptName, String nickname) {
        AdminUserRespDTO user = new AdminUserRespDTO();
        user.setId(userId);
        user.setNickname(nickname);
        user.setDeptId(deptId);
        when(adminUserApi.getUser(userId)).thenReturn(user);
        DeptRespDTO dept = new DeptRespDTO();
        dept.setId(deptId);
        dept.setName(deptName);
        when(deptApi.getDept(deptId)).thenReturn(dept);
    }

}