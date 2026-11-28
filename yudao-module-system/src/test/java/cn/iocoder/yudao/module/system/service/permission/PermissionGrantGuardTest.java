package cn.iocoder.yudao.module.system.service.permission;

import cn.hutool.core.util.ReflectUtil;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleMenuDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.UserRoleDO;
import cn.iocoder.yudao.module.system.dal.mysql.permission.RoleMapper;
import cn.iocoder.yudao.module.system.dal.mysql.permission.RoleMenuMapper;
import cn.iocoder.yudao.module.system.dal.mysql.permission.UserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.test.core.util.AssertUtils.assertServiceException;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.ROLE_ASSIGN_PROTECTED_DENIED;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.ROLE_MENU_GRANT_ESCALATION_DENIED;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link PermissionGrantGuard} 的单元测试
 *
 * <p>覆盖两条自提权路径：给角色补菜单、给自己分配权限更大的角色。
 */
public class PermissionGrantGuardTest {

    /** 总经理：super_admin + gm */
    private static final Long GM_USER_ID = 1L;
    /** IT 超管：it_admin + ops_admin，不含 super_admin */
    private static final Long OPS_USER_ID = 2059L;
    /** 新建的空账号 */
    private static final Long NEW_USER_ID = 4000L;

    /** 角色：1 超级管理员 / 1007 总经理 / 1010 财务管理员 / 1029 IT主管 / 1039 IT超管 */
    private static final Long ROLE_SUPER_ADMIN = 1L;
    private static final Long ROLE_GM = 1007L;
    private static final Long ROLE_FIN_ADMIN = 1010L;
    private static final Long ROLE_IT_ADMIN = 1029L;
    private static final Long ROLE_OPS_ADMIN = 1039L;

    /** 财务菜单（张超没有） */
    private static final Long MENU_FINANCE = 679L;
    /** 张超已有的菜单 */
    private static final Long MENU_USER = 30L;
    private static final Long MENU_ROLE = 5L;

    private PermissionGrantGuard guard;

    @BeforeEach
    public void setUp() {
        Map<Long, RoleDO> roles = new HashMap<>();
        roles.put(ROLE_SUPER_ADMIN, new RoleDO().setId(ROLE_SUPER_ADMIN).setName("超级管理员").setCode("super_admin"));
        roles.put(ROLE_GM, new RoleDO().setId(ROLE_GM).setName("总经理").setCode("gm"));
        roles.put(ROLE_FIN_ADMIN, new RoleDO().setId(ROLE_FIN_ADMIN).setName("财务管理员").setCode("fin_admin"));
        roles.put(ROLE_IT_ADMIN, new RoleDO().setId(ROLE_IT_ADMIN).setName("IT主管").setCode("it_admin"));
        roles.put(ROLE_OPS_ADMIN, new RoleDO().setId(ROLE_OPS_ADMIN).setName("IT超管").setCode("ops_admin"));

        // 角色 -> 菜单
        Map<Long, Set<Long>> roleMenus = new HashMap<>();
        roleMenus.put(ROLE_FIN_ADMIN, Set.of(MENU_FINANCE, MENU_USER));
        roleMenus.put(ROLE_IT_ADMIN, Set.of(MENU_ROLE));
        roleMenus.put(ROLE_OPS_ADMIN, Set.of(MENU_ROLE, MENU_USER));

        // 用户 -> 角色
        Map<Long, Set<Long>> userRoles = new HashMap<>();
        userRoles.put(GM_USER_ID, Set.of(ROLE_SUPER_ADMIN, ROLE_GM));
        userRoles.put(OPS_USER_ID, Set.of(ROLE_IT_ADMIN, ROLE_OPS_ADMIN));

        RoleMapper roleMapper = mock(RoleMapper.class);
        when(roleMapper.selectByIds(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream().map(roles::get).filter(Objects::nonNull).collect(Collectors.toList());
        });
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        when(userRoleMapper.selectListByUserId(org.mockito.ArgumentMatchers.anyLong())).thenAnswer(invocation -> {
            Long userId = invocation.getArgument(0);
            return userRoles.getOrDefault(userId, new HashSet<>()).stream()
                    .map(roleId -> new UserRoleDO().setUserId(userId).setRoleId(roleId))
                    .collect(Collectors.toList());
        });
        RoleMenuMapper roleMenuMapper = mock(RoleMenuMapper.class);
        when(roleMenuMapper.selectListByRoleId(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> roleIds = invocation.getArgument(0);
            return roleIds.stream()
                    .flatMap(roleId -> roleMenus.getOrDefault(roleId, new HashSet<>()).stream())
                    .map(menuId -> new RoleMenuDO().setMenuId(menuId))
                    .collect(Collectors.toList());
        });

        guard = new PermissionGrantGuard();
        ReflectUtil.setFieldValue(guard, "roleMapper", roleMapper);
        ReflectUtil.setFieldValue(guard, "userRoleMapper", userRoleMapper);
        ReflectUtil.setFieldValue(guard, "roleMenuMapper", roleMenuMapper);
        ReflectUtil.setFieldValue(guard, "enabled", true);
        ReflectUtil.setFieldValue(guard, "bypassRoleCodes", new String[]{"super_admin"});
        ReflectUtil.setFieldValue(guard, "protectedRoleCodes", new String[]{"gm", "super_admin"});
    }

    @Test
    public void testAssignUserRole_itAdminGrantSuperAdmin_denied() {
        // 张超给新账号挂超管角色 → 必须拦住，否则账号护栏形同虚设
        assertServiceException(() -> guard.checkAssignUserRole(OPS_USER_ID, NEW_USER_ID, List.of(ROLE_SUPER_ADMIN)),
                ROLE_ASSIGN_PROTECTED_DENIED, "超级管理员");
    }

    @Test
    public void testAssignUserRole_itAdminGrantGm_denied() {
        assertServiceException(() -> guard.checkAssignUserRole(OPS_USER_ID, NEW_USER_ID, List.of(ROLE_GM)),
                ROLE_ASSIGN_PROTECTED_DENIED, "总经理");
    }

    @Test
    public void testAssignUserRole_gmGrantSuperAdmin_allowed() {
        // 总经理本人分配超管角色，属正常交接场景
        assertDoesNotThrow(() -> guard.checkAssignUserRole(GM_USER_ID, NEW_USER_ID, List.of(ROLE_SUPER_ADMIN)));
    }

    @Test
    public void testAssignUserRole_itAdminAssignSelfFinanceRole_denied() {
        // 张超给自己挂财务角色 → 财务菜单不是他已有的
        assertServiceException(() -> guard.checkAssignUserRole(OPS_USER_ID, OPS_USER_ID, List.of(ROLE_FIN_ADMIN)),
                ROLE_MENU_GRANT_ESCALATION_DENIED, "给自己分配角色", 1);
    }

    @Test
    public void testAssignUserRole_itAdminAssignSelfOwnRole_allowed() {
        // 给自己补一个自己已持有的角色，不算提权
        assertDoesNotThrow(() -> guard.checkAssignUserRole(OPS_USER_ID, OPS_USER_ID, List.of(ROLE_IT_ADMIN)));
    }

    @Test
    public void testAssignUserRole_itAdminAssignOthersFinanceRole_allowed() {
        // 给他人分配角色不受限，避免破坏人事等正常开户流程
        assertDoesNotThrow(() -> guard.checkAssignUserRole(OPS_USER_ID, NEW_USER_ID, List.of(ROLE_FIN_ADMIN)));
    }

    @Test
    public void testAssignRoleMenu_itAdminGrantFinanceMenu_denied() {
        // 张超给自己的角色补财务菜单 → 必须拦住
        assertServiceException(() -> guard.checkAssignRoleMenu(OPS_USER_ID, ROLE_OPS_ADMIN, List.of(MENU_FINANCE)),
                ROLE_MENU_GRANT_ESCALATION_DENIED, "给角色授权菜单", 1);
    }

    @Test
    public void testAssignRoleMenu_itAdminGrantOwnMenu_allowed() {
        assertDoesNotThrow(() -> guard.checkAssignRoleMenu(OPS_USER_ID, ROLE_OPS_ADMIN, List.of(MENU_USER)));
    }

    @Test
    public void testAssignRoleMenu_gmGrantFinanceMenu_allowed() {
        assertDoesNotThrow(() -> guard.checkAssignRoleMenu(GM_USER_ID, ROLE_OPS_ADMIN, List.of(MENU_FINANCE)));
    }

    @Test
    public void testAssignRoleMenu_noLoginContext_allowed() {
        // 系统内部调用（无登录上下文）放行，避免破坏租户初始化等链路
        assertDoesNotThrow(() -> guard.checkAssignRoleMenu(null, ROLE_OPS_ADMIN, List.of(MENU_FINANCE)));
        assertDoesNotThrow(() -> guard.checkAssignUserRole(null, NEW_USER_ID, List.of(ROLE_SUPER_ADMIN)));
    }

}
