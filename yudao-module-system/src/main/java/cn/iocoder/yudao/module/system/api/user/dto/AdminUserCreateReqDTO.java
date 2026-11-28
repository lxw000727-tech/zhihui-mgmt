package cn.iocoder.yudao.module.system.api.user.dto;

import lombok.Data;

import java.util.Set;

/**
 * Admin 用户创建 Request DTO
 *
 * 供其他模块（如 AI 模块的新增用户卡片确认）通过 {@link cn.iocoder.yudao.module.system.api.user.AdminUserApi} 创建用户使用。
 */
@Data
public class AdminUserCreateReqDTO {

    /** 用户账号 */
    private String username;
    /** 用户昵称（姓名） */
    private String nickname;
    /** 手机号码 */
    private String mobile;
    /** 邮箱 */
    private String email;
    /** 部门编号 */
    private Long deptId;
    /** 岗位编号数组 */
    private Set<Long> postIds;
    /** 性别：1 男 2 女 0 未知 */
    private Integer sex;
    /** 备注（可承载籍贯、住址等非标准字段） */
    private String remark;
    /** 初始密码 */
    private String password;

}