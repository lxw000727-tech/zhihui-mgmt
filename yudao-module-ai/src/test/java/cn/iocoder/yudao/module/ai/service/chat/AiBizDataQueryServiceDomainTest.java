package cn.iocoder.yudao.module.ai.service.chat;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.ai.dal.mysql.biz.AiBizDataQueryMapper;
import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 阶段一：小普智询 STOCK / WORK_ORDER / QC / PURCHASE / EQUIPMENT 域
 * 意图识别 + 部门矩阵守卫 + 审计落库 三件套验证（SALE 域已有单独测试）
 */
class AiBizDataQueryServiceDomainTest extends BaseMockitoUnitTest {

    @InjectMocks
    private AiBizDataQueryService service;

    @Mock
    private AiBizDataQueryMapper bizMapper;
    @Mock
    private AdminUserApi adminUserApi;
    @Mock
    private DeptApi deptApi;
    @Mock
    private PermissionApi permissionApi;
    @Mock
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUpTenant() {
        TenantContextHolder.setTenantId(1L);
    }

    @AfterEach
    void tearDownTenant() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("STOCK：原料仓可查，返回库存数据并写审计")
    void testStockAllowed() {
        mockUser(9601L, 20018L, "原料仓");
        when(bizMapper.stockSummary()).thenReturn(List.of(Map.of("物料种类", 12, "总数量", 345)));
        when(bizMapper.stockTopItems()).thenReturn(List.of(Map.of("物料名称", "PP纺粘无纺布", "库存数量", 100)));

        AiBizDataQueryService.BizQueryResult result = service.query("查一下库存现有量", 9601L);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("【库存】"));
        verifyAudit();
    }

    @Test
    @DisplayName("WORK_ORDER：生产部可查，返回工单数据并写审计")
    void testWorkOrderAllowed() {
        mockUser(9601L, 20009L, "生产部");
        when(bizMapper.workOrderCountByStatus()).thenReturn(List.of(Map.of("status", 1, "cnt", 5)));
        when(bizMapper.workOrderRecent()).thenReturn(List.of(Map.of("工单号", "MO001", "status", 1)));

        AiBizDataQueryService.BizQueryResult result = service.query("生产工单进度", 9601L);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("【生产工单】"));
        verifyAudit();
    }

    @Test
    @DisplayName("QC：质量部可查，返回检验数据并写审计")
    void testQcAllowed() {
        mockUser(9602L, 20013L, "质量部");
        when(bizMapper.iqcSummary()).thenReturn(List.of(Map.of("检验单总数", 3, "合格数", 28, "不良数", 2)));
        when(bizMapper.iqcRecent()).thenReturn(List.of(Map.of("检验单号", "IQC001", "status", 1)));

        AiBizDataQueryService.BizQueryResult result = service.query("质检合格率情况", 9602L);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("【质量检验】"));
        verifyAudit();
    }

    @Test
    @DisplayName("PURCHASE：采购部可查，返回采购单数据并写审计")
    void testPurchaseAllowed() {
        mockUser(9603L, 20008L, "采购部");
        when(bizMapper.purchaseCountByStatus()).thenReturn(List.of(Map.of("status", 20, "cnt", 2)));
        when(bizMapper.purchaseRecent()).thenReturn(List.of(Map.of("采购单号", "CG001", "status", 20)));

        AiBizDataQueryService.BizQueryResult result = service.query("采购订单情况", 9603L);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("【采购订单】"));
        verifyAudit();
    }

    @Test
    @DisplayName("EQUIPMENT：设备维修组可查，返回设备数据并写审计")
    void testEquipmentAllowed() {
        mockUser(9604L, 20012L, "设备维修组");
        when(bizMapper.equipmentSummary()).thenReturn(List.of(Map.of("设备台账总数", 20, "维修单总数", 3)));

        AiBizDataQueryService.BizQueryResult result = service.query("设备台账和维修情况", 9604L);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("【设备】"));
        verifyAudit();
    }

    @Test
    @DisplayName("守卫：人力资源部问库存 → DENY，并写越权审计")
    void testStockDeniedWithoutQuery() {
        mockUser(9605L, 20023L, "人力资源部");

        AiBizDataQueryService.BizQueryResult result = service.query("库存情况", 9605L);

        assertEquals(AiBizDataQueryService.Type.DENY, result.type());
        assertTrue(result.text().contains("业务上下游"));
        verifyAudit();
    }

    // ==================== 夹具 ====================

    private void mockUser(Long userId, Long deptId, String deptName) {
        AdminUserRespDTO user = new AdminUserRespDTO();
        user.setId(userId);
        user.setNickname("测试用户");
        user.setDeptId(deptId);
        lenient().when(adminUserApi.getUser(userId)).thenReturn(user);
        DeptRespDTO dept = new DeptRespDTO();
        dept.setId(deptId);
        dept.setName(deptName);
        lenient().when(deptApi.getDept(deptId)).thenReturn(dept);
        lenient().when(permissionApi.hasAnyRoles(anyLong(), any(String[].class))).thenReturn(false);
    }

    private void verifyAudit() {
        verify(jdbcTemplate, atLeastOnce()).update(anyString(), any(Object[].class));
    }

}