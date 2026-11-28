package cn.iocoder.yudao.module.system.service.permission;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjUtil;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.UserRoleDO;
import cn.iocoder.yudao.module.system.dal.mysql.permission.RoleMapper;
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
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.PROTECTED_ACCOUNT_OPERATION_DENIED;

/**
 * 受保护账号操作护栏
 *
 * <p>解决的问题：IT 超管（ops_admin）拥有 {@code system:user:update} / {@code system:user:update-password}
 * 等权限，若不额外拦截，可以直接重置总经理密码后以其身份登录，或把总经理的角色全部摘掉。
 *
 * <p>规则：当「目标账号」持有受保护角色时，只有以下两种操作人可以通过：
 * <ol>
 *     <li>目标账号本人：允许修改自己的资料与密码（自助场景）</li>
 *     <li>持有豁免角色的操作人：默认 {@code super_admin}，即系统唯一的业务超管</li>
 * </ol>
 * 其余一律拒绝。受保护的是「角色代码」而不是某个人，人员变动时无需改代码。
 *
 * <p>配置项（代码内已有默认值，不配置也能生效，需要调整时在 yaml 追加即可）：
 * <pre>
 * yudao:
 *   security:
 *     protected-account:
 *       enabled: true                      # 总开关
 *       role-codes: gm,super_admin         # 受保护的角色代码
 *       bypass-role-codes: super_admin     # 可跨人操作的豁免角色代码
 * </pre>
 *
 * <p>注意：本护栏只拦截应用层。直连数据库的改动无法拦截，因此所有针对受保护账号的操作
 * 仍应通过 {@code system_operate_log} 审计留痕。
 *
 * @author yudao
 */
@Component
@Slf4j
public class ProtectedAccountGuard {

    @Resource
    private RoleMapper roleMapper;
    @Resource
    private UserRoleMapper userRoleMapper;

    /**
     * 总开关。关闭后本护栏全部放行（仅建议在数据初始化等特殊场景临时关闭）
     */
    @Value("${yudao.security.protected-account.enabled:true}")
    private boolean enabled;

    /**
     * 受保护的角色代码：目标账号持有其中任一角色，即视为受保护账号
     */
    @Value("${yudao.security.protected-account.role-codes:gm,super_admin}")
    private String[] protectedRoleCodes;

    /**
     * 豁免角色代码：操作人持有其中任一角色，即可跨人操作受保护账号
     */
    @Value("${yudao.security.protected-account.bypass-role-codes:super_admin}")
    private String[] bypassRoleCodes;

    /**
     * 以当前登录用户为操作人，校验是否允许操作目标账号
     *
     * @param targetUserId 目标用户编号
     * @param action       操作名称，用于失败提示与日志，例如「重置密码」
     */
    public void check(Long targetUserId, String action) {
        check(SecurityFrameworkUtils.getLoginUserId(), targetUserId, action);
    }

    /**
     * 显式指定操作人，校验是否允许操作目标账号
     *
     * @param operatorId   操作人用户编号。为空表示系统内部调用（无登录上下文），直接放行并记录警告
     * @param targetUserId 目标用户编号
     * @param action       操作名称
     */
    public void check(Long operatorId, Long targetUserId, String action) {
        if (!enabled || targetUserId == null) {
            return;
        }
        // 1. 本人操作自己：放行（改自己的资料、改自己的密码）
        if (ObjUtil.equal(operatorId, targetUserId)) {
            return;
        }
        // 2. 目标账号不属于受保护账号：放行
        Set<String> protectedCodes = toCodeSet(protectedRoleCodes);
        Set<String> hitRoleNames = getHitRoleNames(targetUserId, protectedCodes);
        if (CollUtil.isEmpty(hitRoleNames)) {
            return;
        }
        // 3. 无登录上下文的系统内部调用：放行，但留痕，便于事后审计异常路径
        if (operatorId == null) {
            log.warn("[check][目标账号({}) 为受保护账号({})，操作({}) 无登录上下文，已放行，请确认调用来源]",
                    targetUserId, hitRoleNames, action);
            return;
        }
        // 4. 操作人持有豁免角色：放行
        if (!getHitRoleNames(operatorId, toCodeSet(bypassRoleCodes)).isEmpty()) {
            return;
        }
        // 5. 其余一律拒绝
        log.warn("[check][操作人({}) 试图对受保护账号({}) 执行({})，已拒绝]", operatorId, targetUserId, action);
        throw exception(PROTECTED_ACCOUNT_OPERATION_DENIED, String.join("/", hitRoleNames), action);
    }

    /**
     * 判断目标账号是否受保护（不抛异常，供前端置灰按钮等场景使用）
     */
    public boolean isProtected(Long userId) {
        return !getHitRoleNames(userId, toCodeSet(protectedRoleCodes)).isEmpty();
    }

    /**
     * 判断操作人是否持有豁免角色（默认 {@code super_admin}）
     *
     * <p>供「角色下拉是否展示受保护角色」等场景复用，避免各处重复写死角色代码
     */
    public boolean hasBypassRole(Long userId) {
        return !getHitRoleNames(userId, toCodeSet(bypassRoleCodes)).isEmpty();
    }

    /**
     * 受保护的角色代码集合
     *
     * <p>护栏关闭时返回空集合，表示调用方无需做任何过滤
     */
    public Set<String> getProtectedRoleCodes() {
        return enabled ? toCodeSet(protectedRoleCodes) : new LinkedHashSet<>();
    }

    /**
     * 获得用户在给定角色代码集合中命中的角色名称
     */
    private Set<String> getHitRoleNames(Long userId, Set<String> roleCodes) {
        if (userId == null || CollUtil.isEmpty(roleCodes)) {
            return new LinkedHashSet<>();
        }
        // 2. 用户实际持有的角色编号
        Set<Long> userRoleIds = userRoleMapper.selectListByUserId(userId).stream()
                .map(UserRoleDO::getRoleId)
                .collect(Collectors.toSet());
        if (CollUtil.isEmpty(userRoleIds)) {
            return new LinkedHashSet<>();
        }
        // 3. 按配置顺序回填命中的角色名称，保证提示语稳定
        return roleCodes.stream()
                .map(roleMapper::selectByCode)
                .filter(Objects::nonNull)
                .filter(role -> userRoleIds.contains(role.getId()))
                .map(RoleDO::getName)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> toCodeSet(Collection<String> codes) {
        if (CollUtil.isEmpty(codes)) {
            return new LinkedHashSet<>();
        }
        return codes.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(code -> !code.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Set<String> toCodeSet(String[] codes) {
        return codes == null ? new LinkedHashSet<>() : toCodeSet(java.util.Arrays.asList(codes));
    }

}
