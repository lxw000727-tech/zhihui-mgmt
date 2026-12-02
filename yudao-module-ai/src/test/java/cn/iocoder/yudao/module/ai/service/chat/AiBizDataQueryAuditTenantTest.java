package cn.iocoder.yudao.module.ai.service.chat;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;

/** L170：AI 查询审计 tenant_id 取当前租户上下文，不再写死 1 */
class AiBizDataQueryAuditTenantTest extends BaseMockitoUnitTest {

    @InjectMocks
    private AiBizDataQueryService service;

    @Mock
    private AdminUserApi adminUserApi;
    @Mock
    private DeptApi deptApi;
    @Mock
    private PermissionApi permissionApi;
    @Mock
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("租户 100 提问：审计行 tenant_id 写入 100")
    void testAuditUsesCurrentTenant() {
        TenantContextHolder.setTenantId(100L);

        service.insertAudit(9001L, "测试问题", "AI_BIZ_QUERY", "SALE");

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).update(anyString(), captor.capture());
        Object[] args = captor.getValue();
        assertEquals(7, args.length);
        assertEquals(100L, args[6]);
    }
}