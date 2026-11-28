package cn.iocoder.yudao.module.system.service.permission;

import cn.hutool.core.util.ReflectUtil;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.UserRoleDO;
import cn.iocoder.yudao.module.system.dal.mysql.permission.RoleMapper;
import cn.iocoder.yudao.module.system.dal.mysql.permission.UserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.iocoder.yudao.framework.test.core.util.AssertUtils.assertServiceException;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.PROTECTED_ACCOUNT_OPERATION_DENIED;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link ProtectedAccountGuard} 的单元测试
 *
 * <p>覆盖「IT 超管不得改动总经理账号」这一安全边界的 6 种场景。
 */
public class ProtectedAccountGuardTest {

    /** 总经理：gm + super_admin */
    private static final Long GM_USER_ID = 1L;
    /** IT 超管：it_admin + ops_admin，不含 super_admin */
    private static final Long OPS_USER_ID = 2059L;
    /** 普通业务员 */
    private static final Long STAFF_USER_ID = 3000L;

    private ProtectedAccountGuard guard;

    @BeforeEach
    public void setUp() {
        RoleMapper roleMapper = mock(RoleMapper.class);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);

        RoleDO superAdmin = new RoleDO().setId(1L).setName("超级管理员").setCode("super_admin");
        RoleDO gm = new RoleDO().setId(1007L).setName("总经理").setCode("gm");
        when(roleMapper.selectByCode("super_admin")).thenReturn(superAdmin);
        when(roleMapper.selectByCode("gm")).thenReturn(gm);

        when(userRoleMapper.selectListByUserId(GM_USER_ID)).thenReturn(List.of(
                new UserRoleDO().setUserId(GM_USER_ID).setRoleId(1L),
                new UserRoleDO().setUserId(GM_USER_ID).setRoleId(1007L)));
        when(userRoleMapper.selectListByUserId(OPS_USER_ID)).thenReturn(List.of(
                new UserRoleDO().setUserId(OPS_USER_ID).setRoleId(1029L),
                new UserRoleDO().setUserId(OPS_USER_ID).setRoleId(1039L)));
        when(userRoleMapper.selectListByUserId(STAFF_USER_ID)).thenReturn(List.of(
                new UserRoleDO().setUserId(STAFF_USER_ID).setRoleId(1002L)));

        guard = new ProtectedAccountGuard();
        ReflectUtil.setFieldValue(guard, "roleMapper", roleMapper);
        ReflectUtil.setFieldValue(guard, "userRoleMapper", userRoleMapper);
        ReflectUtil.setFieldValue(guard, "enabled", true);
        ReflectUtil.setFieldValue(guard, "protectedRoleCodes", new String[]{"gm", "super_admin"});
        ReflectUtil.setFieldValue(guard, "bypassRoleCodes", new String[]{"super_admin"});
    }

    @Test
    public void testCheck_itAdminResetGmPassword_denied() {
        assertServiceException(() -> guard.check(OPS_USER_ID, GM_USER_ID, "重置密码"),
                PROTECTED_ACCOUNT_OPERATION_DENIED, "总经理/超级管理员", "重置密码");
    }

    @Test
    public void testCheck_itAdminChangeGmRole_denied() {
        assertServiceException(() -> guard.check(OPS_USER_ID, GM_USER_ID, "变更角色"),
                PROTECTED_ACCOUNT_OPERATION_DENIED, "总经理/超级管理员", "变更角色");
    }

    @Test
    public void testCheck_gmOperateSelf_allowed() {
        // 总经理改自己的资料、密码，属自助场景，必须放行
        assertDoesNotThrow(() -> guard.check(GM_USER_ID, GM_USER_ID, "修改账号资料"));
        assertDoesNotThrow(() -> guard.check(GM_USER_ID, GM_USER_ID, "重置密码"));
    }

    @Test
    public void testCheck_itAdminOperateStaff_allowed() {
        // IT 超管维护普通员工不受影响
        assertDoesNotThrow(() -> guard.check(OPS_USER_ID, STAFF_USER_ID, "重置密码"));
    }

    @Test
    public void testCheck_staffOperateGm_denied() {
        // 普通业务员同样不能操作总经理账号
        assertServiceException(() -> guard.check(STAFF_USER_ID, GM_USER_ID, "禁用账号"),
                PROTECTED_ACCOUNT_OPERATION_DENIED, "总经理/超级管理员", "禁用账号");
    }

    @Test
    public void testCheck_noLoginContext_allowed() {
        // 系统内部调用（无登录上下文）放行，避免破坏租户初始化、用户导入等链路
        assertDoesNotThrow(() -> guard.check(null, GM_USER_ID, "重置密码"));
    }

    @Test
    public void testIsProtected() {
        assertTrue(guard.isProtected(GM_USER_ID));
        assertFalse(guard.isProtected(OPS_USER_ID));
        assertFalse(guard.isProtected(STAFF_USER_ID));
        assertFalse(guard.isProtected(null));
    }

}
