package cn.iocoder.yudao.module.system.service.permission;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjUtil;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleMenuDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.UserRoleDO;
import cn.iocoder.yudao.module.system.dal.mysql.permission.RoleMapper;
import cn.iocoder.yudao.module.system.dal.mysql.permission.RoleMenuMapper;
import cn.iocoder.yudao.module.system.dal.mysql.permission.UserRoleMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.ROLE_ASSIGN_PROTECTED_DENIED;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.ROLE_MENU_GRANT_ESCALATION_DENIED;

/**
 * 权限授予越权护栏（防提权）
 *
 * <p>解决的问题：只要一个人能操作「角色管理」和「用户管理」，他就有两条零成本的自提权路径：
 * <ol>
 *     <li>在角色管理里，给自己的角色补上本没有的菜单（例如给 ops_admin 加回财务菜单）</li>
 *     <li>在用户管理里，给自己分配一个权限更大的角色（例如把自己改成财务角色）</li>
 * </ol>
 * 两条路径都不需要改数据库、不需要审批，几十秒即可完成，会让「角色按岗位精确授权」的设计失效。
 *
 * <p>本护栏守住三条规则：
 * <ol>
 *     <li>受保护角色（默认 gm / super_admin）只有豁免角色（默认 super_admin）可以分配</li>
 *     <li>给自己分配角色时，新角色的菜单必须是自己已有菜单的子集</li>
 *     <li>给角色授权菜单时，新增的菜单必须是自己已拥有的菜单</li>
 * </ol>
 *
 * <p>只校验「新增」的部分（增量），因此允许维护一个自己看不全的角色（例如只删不加），
 * 不会让非超级管理员的日常角色维护彻底不可用。
 *
 * <p>配置项（均有默认值）：
 * <pre>
 * yudao:
 *   security:
 *     escalation-guard:
 *       enabled: true
 *       bypass-role-codes: super_admin
 *     protected-account:
 *       role-codes: gm,super_admin
 * </pre>
 *
 * @author yudao
 */
@Component
@Slf4j
public class PermissionGrantGuard {

    @Resource
    private RoleMapper roleMapper;
    @Resource
    private UserRoleMapper userRoleMapper;
    @Resource
    private RoleMenuMapper roleMenuMapper;

    @Value("${yudao.security.escalation-guard.enabled:true}")
    private boolean enabled;

    /**
     * 豁免角色：持有该角色的人不受本护栏限制
     */
    @Value("${yudao.security.escalation-guard.bypass-role-codes:super_admin}")
    private String[] bypassRoleCodes;

    /**
     * 受保护角色：不允许被非豁免角色分配出去
     */
    @Value("${yudao.security.protected-account.role-codes:gm,super_admin}")
    private String[] protectedRoleCodes;

    /**
     * 校验「给用户分配角色」是否越权
     *
     * @param targetUserId  目标用户编号
     * @param createRoleIds 本次新增分配的角色编号（增量）
     */
    public void checkAssignUserRole(Long targetUserId, Collection<Long> createRoleIds) {
        checkAssignUserRole(getOperatorId(), targetUserId, createRoleIds);
    }

    /**
     * 校验「给用户分配角色」是否越权（显式指定操作人，便于测试与内部调用）
     *
     * @param operatorId    操作人用户编号。为空表示无登录上下文，直接放行
     * @param targetUserId  目标用户编号
     * @param createRoleIds 本次新增分配的角色编号（增量）
     */
    public void checkAssignUserRole(Long operatorId, Long targetUserId, Collection<Long> createRoleIds) {
        if (!enabled || operatorId == null || CollUtil.isEmpty(createRoleIds)) {
            return;
        }
        if (hasAnyRoleCode(operatorId, bypassRoleCodes)) {
            return;
        }
        // 规则一：受保护角色只有豁免角色可以分配，否则可以通过「新建用户 + 赋予超管」绕开账号护栏
        Set<String> protectedCodes = toCodeSet(protectedRoleCodes);
        Set<String> hitRoleNames = roleMapper.selectByIds(createRoleIds).stream()
                .filter(role -> protectedCodes.contains(role.getCode()))
                .map(RoleDO::getName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (!hitRoleNames.isEmpty()) {
            log.warn("[checkAssignUserRole][操作人({}) 试图给用户({}) 分配受保护角色({})，已拒绝]",
                    operatorId, targetUserId, hitRoleNames);
            throw exception(ROLE_ASSIGN_PROTECTED_DENIED, String.join("/", hitRoleNames));
        }
        // 规则二：给自己分配角色时，不能给自己加上本来没有的菜单
        if (!ObjUtil.equal(operatorId, targetUserId)) {
            return;
        }
        Set<Long> exceedMenuIds = convertMenuIds(createRoleIds);
        exceedMenuIds.removeAll(getMenuIdsByUserId(operatorId));
        if (!exceedMenuIds.isEmpty()) {
            log.warn("[checkAssignUserRole][操作人({}) 试图给自己分配更高权限的角色，超出 {} 项菜单，已拒绝]",
                    operatorId, exceedMenuIds.size());
            throw exception(ROLE_MENU_GRANT_ESCALATION_DENIED, "给自己分配角色", exceedMenuIds.size());
        }
    }

    /**
     * 校验「给角色授权菜单」是否越权
     *
     * @param roleId        角色编号
     * @param createMenuIds 本次新增授权的菜单编号（增量）
     */
    public void checkAssignRoleMenu(Long roleId, Collection<Long> createMenuIds) {
        checkAssignRoleMenu(getOperatorId(), roleId, createMenuIds);
    }

    /**
     * 校验「给角色授权菜单」是否越权（显式指定操作人，便于测试与内部调用）
     *
     * @param operatorId    操作人用户编号。为空表示无登录上下文，直接放行
     * @param roleId        角色编号
     * @param createMenuIds 本次新增授权的菜单编号（增量）
     */
    public void checkAssignRoleMenu(Long operatorId, Long roleId, Collection<Long> createMenuIds) {
        if (!enabled || operatorId == null || CollUtil.isEmpty(createMenuIds)) {
            return;
        }
        if (hasAnyRoleCode(operatorId, bypassRoleCodes)) {
            return;
        }
        // 规则三：只能授出自己拥有的菜单
        Set<Long> exceedMenuIds = new LinkedHashSet<>(createMenuIds);
        exceedMenuIds.removeAll(getMenuIdsByUserId(operatorId));
        if (!exceedMenuIds.isEmpty()) {
            log.warn("[checkAssignRoleMenu][操作人({}) 试图给角色({}) 授出自己未拥有的 {} 项菜单，已拒绝]",
                    operatorId, roleId, exceedMenuIds.size());
            throw exception(ROLE_MENU_GRANT_ESCALATION_DENIED, "给角色授权菜单", exceedMenuIds.size());
        }
    }

    /**
     * 获得当前登录用户编号；无登录上下文（系统内部调用）时返回 null，由调用方放行
     */
    private Long getOperatorId() {
        Long operatorId = SecurityFrameworkUtils.getLoginUserId();
        if (operatorId == null && enabled) {
            log.warn("[getOperatorId][无登录上下文，跳过越权校验，请确认调用来源]");
        }
        return operatorId;
    }

    /**
     * 判断用户是否持有给定角色代码中的任意一个
     */
    private boolean hasAnyRoleCode(Long userId, String[] roleCodes) {
        Set<String> codes = toCodeSet(roleCodes);
        if (CollUtil.isEmpty(codes)) {
            return false;
        }
        Set<Long> roleIds = userRoleMapper.selectListByUserId(userId).stream()
                .map(UserRoleDO::getRoleId)
                .collect(Collectors.toSet());
        if (CollUtil.isEmpty(roleIds)) {
            return false;
        }
        return roleMapper.selectByIds(roleIds).stream()
                .anyMatch(role -> codes.contains(role.getCode()));
    }

    private Set<Long> getMenuIdsByUserId(Long userId) {
        Set<Long> roleIds = userRoleMapper.selectListByUserId(userId).stream()
                .map(UserRoleDO::getRoleId)
                .collect(Collectors.toSet());
        return convertMenuIds(roleIds);
    }

    private Set<Long> convertMenuIds(Collection<Long> roleIds) {
        if (CollUtil.isEmpty(roleIds)) {
            return new LinkedHashSet<>();
        }
        return roleMenuMapper.selectListByRoleId(roleIds).stream()
                .map(RoleMenuDO::getMenuId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> toCodeSet(String[] codes) {
        if (codes == null) {
            return new LinkedHashSet<>();
        }
        return java.util.Arrays.stream(codes)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(code -> !code.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

}
