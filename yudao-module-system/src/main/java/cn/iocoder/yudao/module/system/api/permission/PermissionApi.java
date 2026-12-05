package cn.iocoder.yudao.module.system.api.permission;

import cn.iocoder.yudao.framework.common.biz.system.permission.PermissionCommonApi;

import java.util.Collection;
import java.util.Set;

/**
 * 权限 API 接口
 *
 * @author 拓普 ERP
 */
public interface PermissionApi extends PermissionCommonApi {

    /**
     * 获得拥有多个角色的用户编号集合
     *
     * @param roleIds 角色编号集合
     * @return 用户编号集合
     */
    Set<Long> getUserRoleIdListByRoleIds(Collection<Long> roleIds);

    /**
     * 按角色编码获得用户编号集合（阶段二第 2 部分：发运通知定位 ship_staff 成员）。
     *
     * <p>只返回**启用状态**的角色成员；租户由当前上下文决定。
     *
     * @param roleCodes 角色编码集合
     * @return 用户编号集合（去重、不含空值）
     */
    Set<Long> getUserIdsByRoleCodes(Collection<String> roleCodes);

}
