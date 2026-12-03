package cn.iocoder.yudao.module.ai.tool.function;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 阶段4：部门数据范围。 */
class ToolDataScopeUtilsTest {

    private ToolDataScopeUtils utils;
    private AdminUserApi adminUserApi;
    private DeptApi deptApi;
    private PermissionApi permissionApi;

    @BeforeEach
    void setUp() {
        utils = new ToolDataScopeUtils();
        adminUserApi = mock(AdminUserApi.class);
        deptApi = mock(DeptApi.class);
        permissionApi = mock(PermissionApi.class);
        ReflectionTestUtils.setField(utils, "adminUserApi", adminUserApi);
        ReflectionTestUtils.setField(utils, "deptApi", deptApi);
        ReflectionTestUtils.setField(utils, "permissionApi", permissionApi);
    }

    @Test
    @DisplayName("普通账号：本人部门 + 全部下级部门")
    void testDeptAndChildren() {
        LoginUser login = new LoginUser().setId(9506L);
        when(permissionApi.hasAnyRoles(eq(9506L), any(String[].class))).thenReturn(false);
        when(adminUserApi.getUser(9506L)).thenReturn(new AdminUserRespDTO().setDeptId(20004L));
        when(deptApi.getChildDeptList(20004L)).thenReturn(List.of(new DeptRespDTO().setId(20005L)));
        Set<Long> ids = utils.getDeptIds(new ToolContext(Map.of("LOGIN_USER", login)));
        assertEquals(Set.of(20004L, 20005L), ids);
    }

    @Test
    @DisplayName("总经理角色：全范围返回 null；无部门返回空集")
    void testAllScopeAndNoDept() {
        LoginUser gm = new LoginUser().setId(9504L);
        when(permissionApi.hasAnyRoles(eq(9504L), any(String[].class))).thenReturn(true);
        assertNull(utils.getDeptIds(new ToolContext(Map.of("LOGIN_USER", gm))));

        LoginUser noDept = new LoginUser().setId(9506L);
        when(permissionApi.hasAnyRoles(eq(9506L), any(String[].class))).thenReturn(false);
        when(adminUserApi.getUser(9506L)).thenReturn(new AdminUserRespDTO());
        assertEquals(Set.of(), utils.getDeptIds(new ToolContext(Map.of("LOGIN_USER", noDept))));
    }

    @Test
    @DisplayName("SQL 追加：全范围不加条件；空范围 1=0；正常生成占位符与参数")
    void testAppendScope() {
        StringBuilder all = new StringBuilder(" WHERE tenant_id = ?");
        List<Object> allArgs = new ArrayList<>(List.of(1L));
        assertTrue(ToolDataScopeUtils.appendDeptScope(all, allArgs, null, "dept_id"));
        assertFalse(all.toString().contains("dept_id"));

        StringBuilder none = new StringBuilder(" WHERE tenant_id = ?");
        assertFalse(ToolDataScopeUtils.appendDeptScope(none, new ArrayList<>(), Set.of(), "dept_id"));
        assertTrue(none.toString().contains("1 = 0"));

        StringBuilder scoped = new StringBuilder(" WHERE tenant_id = ?");
        List<Object> args = new ArrayList<>(List.of(1L));
        assertTrue(ToolDataScopeUtils.appendDeptScope(scoped, args, Set.of(20004L, 20005L), "o.dept_id"));
        assertTrue(scoped.toString().contains("o.dept_id IN (?,?)"));
        assertEquals(Set.of(1L, 20004L, 20005L), new java.util.HashSet<>(args));
    }
}
