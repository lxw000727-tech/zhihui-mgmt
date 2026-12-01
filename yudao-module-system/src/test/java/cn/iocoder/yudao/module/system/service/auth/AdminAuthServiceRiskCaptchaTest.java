package cn.iocoder.yudao.module.system.service.auth;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.system.api.sms.SmsCodeApi;
import cn.iocoder.yudao.module.system.controller.admin.auth.vo.AuthLoginReqVO;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.service.logger.LoginLogService;
import cn.iocoder.yudao.module.system.service.member.MemberService;
import cn.iocoder.yudao.module.system.service.oauth2.OAuth2TokenService;
import cn.iocoder.yudao.module.system.service.permission.PermissionService;
import cn.iocoder.yudao.module.system.service.permission.RoleService;
import cn.iocoder.yudao.module.system.service.social.SocialUserService;
import cn.iocoder.yudao.module.system.service.user.AdminUserService;
import com.anji.captcha.model.common.ResponseModel;
import com.anji.captcha.service.CaptchaService;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.AUTH_LOGIN_BAD_CREDENTIALS;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.AUTH_LOGIN_CAPTCHA_REQUIRED;
import static cn.iocoder.yudao.module.system.enums.ErrorCodeConstants.AUTH_LOGIN_LOCKED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 阶段三：风险触发式验证码（登录入口六组契约）
 */
class AdminAuthServiceRiskCaptchaTest extends BaseMockitoUnitTest {

    private static final Long USER_ID = 9500L;
    private static final Long TENANT_ID = 1L;
    private static final String USERNAME = "admin";
    private static final String PASSWORD = "123456";

    @InjectMocks
    private AdminAuthServiceImpl authService;

    @Mock
    private AdminUserService userService;
    @Mock
    private LoginLogService loginLogService;
    @Mock
    private OAuth2TokenService oauth2TokenService;
    @Mock
    private SocialUserService socialUserService;
    @Mock
    private MemberService memberService;
    @Mock
    private Validator validator;
    @Mock
    private CaptchaService captchaService;
    @Mock
    private SmsCodeApi smsCodeApi;
    @Mock
    private PermissionService permissionService;
    @Mock
    private RoleService roleService;
    @Mock
    private AccountUnlockService accountUnlockService;

    private AdminUserDO user;

    @BeforeEach
    void setUp() {
        authService.setCaptchaEnable(false); // 本地环境验证码关闭，风险层应独立生效
        user = new AdminUserDO();
        user.setId(USER_ID);
        user.setTenantId(TENANT_ID);
        user.setUsername(USERNAME);
        user.setPassword("encoded-password");
        user.setStatus(0);
        when(userService.getUserByUsername(USERNAME)).thenReturn(user);
        lenient().when(accountUnlockService.isLocked(TENANT_ID, USERNAME, USER_ID)).thenReturn(false);
    }

    @Test
    @DisplayName("① 触发：失败 1 次后未带验证码 → 专用码 1002000011 拒绝")
    void testCaptchaRequired_missing() {
        when(accountUnlockService.isCaptchaRequired(TENANT_ID, USERNAME, USER_ID)).thenReturn(true);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> authService.login(req(null)));

        assertEquals(AUTH_LOGIN_CAPTCHA_REQUIRED.getCode(), ex.getCode());
        verifyNoInteractions(captchaService); // 未提供时不进入 aj-captcha 校验
    }

    @Test
    @DisplayName("③ 带正确验证码 → 继续走密码校验（错误密码返回账密错误码，而非验证码码）")
    void testCaptchaRequired_validThenPasswordCheck() {
        when(accountUnlockService.isCaptchaRequired(TENANT_ID, USERNAME, USER_ID)).thenReturn(true);
        when(captchaService.verification(any())).thenReturn(ResponseModel.success());
        when(userService.isPasswordMatch(PASSWORD, user.getPassword())).thenReturn(false);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> authService.login(req("captcha-token")));

        assertEquals(AUTH_LOGIN_BAD_CREDENTIALS.getCode(), ex.getCode());
        verify(captchaService).verification(any());
    }

    @Test
    @DisplayName("② 未通过：验证码校验失败 → 专用码 1002000011")
    void testCaptchaRequired_invalid() {
        when(accountUnlockService.isCaptchaRequired(TENANT_ID, USERNAME, USER_ID)).thenReturn(true);
        when(captchaService.verification(any())).thenReturn(ResponseModel.errorMsg("验证码不正确"));

        ServiceException ex = assertThrows(ServiceException.class,
                () -> authService.login(req("bad-token")));

        assertEquals(AUTH_LOGIN_CAPTCHA_REQUIRED.getCode(), ex.getCode());
        verify(captchaService).verification(any());
    }

    @Test
    @DisplayName("⑥ 锁定优先：账号已锁定时不要求验证码，直接返回锁定码")
    void testLockedTakesPrecedenceOverCaptcha() {
        when(accountUnlockService.isLocked(TENANT_ID, USERNAME, USER_ID)).thenReturn(true);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> authService.login(req(null)));

        assertEquals(AUTH_LOGIN_LOCKED.getCode(), ex.getCode());
        verify(accountUnlockService, never()).isCaptchaRequired(anyLong(), anyString(), anyLong());
        verifyNoInteractions(captchaService);
    }

    @Test
    @DisplayName("未触发：本地验证码关闭时不校验验证码，直接走密码校验")
    void testNoTrigger_captchaDisabled() {
        when(accountUnlockService.isCaptchaRequired(TENANT_ID, USERNAME, USER_ID)).thenReturn(false);
        when(userService.isPasswordMatch(PASSWORD, user.getPassword())).thenReturn(false);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> authService.login(req(null)));

        assertEquals(AUTH_LOGIN_BAD_CREDENTIALS.getCode(), ex.getCode());
        verifyNoInteractions(captchaService);
    }

    @Test
    @DisplayName("用户不存在：不做锁定/验证码判定（无 user_id 的失败不计数）")
    void testUserNotFound_skipsRiskChecks() {
        when(userService.getUserByUsername(USERNAME)).thenReturn(null);

        ServiceException ex = assertThrows(ServiceException.class,
                () -> authService.login(req(null)));

        assertEquals(AUTH_LOGIN_BAD_CREDENTIALS.getCode(), ex.getCode());
        verify(accountUnlockService, never()).isLocked(anyLong(), anyString(), anyLong());
        verify(accountUnlockService, never()).isCaptchaRequired(anyLong(), anyString(), anyLong());
    }

    private AuthLoginReqVO req(String captchaVerification) {
        AuthLoginReqVO reqVO = new AuthLoginReqVO();
        reqVO.setUsername(USERNAME);
        reqVO.setPassword(PASSWORD);
        reqVO.setCaptchaVerification(captchaVerification);
        return reqVO;
    }

}