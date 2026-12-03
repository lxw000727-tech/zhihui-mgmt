package cn.iocoder.yudao.module.ai.tool.function;

import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import jakarta.annotation.Resource;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 阶段4：AI 工具部门数据范围。
 *
 * 数据范围 = 当前账号所属部门 + 全部下级部门；super_admin/gm 为全范围（返回 null）。
 * 没有登录用户或部门时返回空集合，工具应返回空结果而不是全量数据。
 */
@Component
public class ToolDataScopeUtils {

    public static final Set<String> ALL_SCOPE_ROLES = Set.of("super_admin", "gm");

    @Resource
    private AdminUserApi adminUserApi;
    @Resource
    private DeptApi deptApi;
    @Resource
    private PermissionApi permissionApi;

    /**
     * @return null 表示全范围；空集合表示无可见部门
     */
    public Set<Long> getDeptIds(ToolContext toolContext) {
        LoginUser loginUser = toolContext != null && toolContext.getContext() != null
                ? (LoginUser) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_LOGIN_USER) : null;
        if (loginUser == null || loginUser.getId() == null) {
            return Set.of();
        }
        if (permissionApi.hasAnyRoles(loginUser.getId(), ALL_SCOPE_ROLES.toArray(new String[0]))) {
            return null;
        }
        AdminUserRespDTO user = adminUserApi.getUser(loginUser.getId());
        if (user == null || user.getDeptId() == null) {
            return Set.of();
        }
        Set<Long> deptIds = new HashSet<>();
        deptIds.add(user.getDeptId());
        List<DeptRespDTO> children = deptApi.getChildDeptList(user.getDeptId());
        if (children != null) {
            children.forEach(dept -> deptIds.add(dept.getId()));
        }
        return deptIds;
    }

    /**
     * 向 SQL WHERE 追加部门范围；返回 false 表示无可见部门，应直接返回空结果。
     */
    public static boolean appendDeptScope(StringBuilder where, List<Object> args, Set<Long> deptIds,
                                          String column) {
        if (deptIds == null) {
            return true;
        }
        if (deptIds.isEmpty()) {
            where.append(" AND 1 = 0");
            return false;
        }
        where.append(" AND ").append(column).append(" IN (");
        int i = 0;
        for (Long deptId : deptIds) {
            if (i++ > 0) {
                where.append(",");
            }
            where.append("?");
            args.add(deptId);
        }
        where.append(")");
        return true;
    }
}
