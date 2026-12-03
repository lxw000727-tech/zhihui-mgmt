package cn.iocoder.yudao.module.system.framework.sensitive;

import cn.hutool.extra.spring.SpringUtil;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.controller.admin.payroll.vo.HrPayrollPageRespVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 序列化层：无权掩码、有权明文。 */
class SensitiveAmountSerializerTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void maskWhenNoLogin() throws Exception {
        HrPayrollPageRespVO vo = new HrPayrollPageRespVO();
        vo.setBaseSalary(new BigDecimal("100.00"));
        String json = mapper.writeValueAsString(vo);
        assertTrue(json.contains("\"baseSalary\":\"***\""), json);
    }

    @Test
    void plainWhenRoleAllowed() throws Exception {
        HrPayrollPageRespVO vo = new HrPayrollPageRespVO();
        vo.setBaseSalary(new BigDecimal("100.00"));
        PermissionApi permissionApi = mock(PermissionApi.class);
        when(permissionApi.hasAnyRoles(eq(9500L), any(String[].class))).thenReturn(true);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class);
             MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(9500L);
            spring.when(() -> SpringUtil.getBean(PermissionApi.class)).thenReturn(permissionApi);
            String json = mapper.writeValueAsString(vo);
            assertTrue(json.contains("\"baseSalary\":100.00"), json);
        }
    }
}
