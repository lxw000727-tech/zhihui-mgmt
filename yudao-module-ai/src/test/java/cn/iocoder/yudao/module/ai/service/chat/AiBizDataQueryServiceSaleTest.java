package cn.iocoder.yudao.module.ai.service.chat;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.ai.dal.mysql.biz.AiBizDataQueryMapper;
import cn.iocoder.yudao.module.system.api.dept.DeptApi;
import cn.iocoder.yudao.module.system.api.dept.dto.DeptRespDTO;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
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
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 阶段四：小普智询 SALE 域覆盖扩展（出库/退货/退款/发票）单测
 */
class AiBizDataQueryServiceSaleTest extends BaseMockitoUnitTest {

    private static final Long USER_ID = 9506L;
    private static final Long DEPT_ID = 20003L;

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
    void setUp() {
        AdminUserRespDTO user = new AdminUserRespDTO();
        user.setId(USER_ID);
        user.setNickname("张伟");
        user.setDeptId(DEPT_ID);
        lenient().when(adminUserApi.getUser(USER_ID)).thenReturn(user);
        DeptRespDTO dept = new DeptRespDTO();
        dept.setId(DEPT_ID);
        dept.setName("销售部");
        lenient().when(deptApi.getDept(DEPT_ID)).thenReturn(dept);
        lenient().when(permissionApi.hasAnyRoles(anyLong(), any(String[].class))).thenReturn(false);
    }

    @Test
    @DisplayName("销售子意图路由：出库/退货/退款/发票/订单")
    void testDetectSaleIntent() {
        assertEquals("OUT", service.detectSaleIntent("查一下销售出库"));
        assertEquals("OUT", service.detectSaleIntent("今天发货情况"));
        assertEquals("RETURN", service.detectSaleIntent("销售退货单"));
        assertEquals("REFUND", service.detectSaleIntent("退款进度"));
        assertEquals("INVOICE", service.detectSaleIntent("开票记录"));
        assertEquals("INVOICE", service.detectSaleIntent("发票列表"));
        assertEquals("ORDER", service.detectSaleIntent("销售订单情况"));
    }

    @Test
    @DisplayName("出库问答：返回单据号 + 数据出处 erp_sale_out")
    void testSaleOutQuery() {
        when(bizMapper.saleOutRecent()).thenReturn(List.of(Map.of(
                "出库单号", "XSCK20261202000003", "客户", "特斯拉", "商品数量", 10, "状态", 20, "签收状态", 1)));

        AiBizDataQueryService.BizQueryResult result = service.query("查一下销售出库", USER_ID);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("XSCK20261202000003"));
        assertTrue(result.text().contains("数据出处：只读 SQL · erp_sale_out"));
    }

    @Test
    @DisplayName("退货问答：返回退货单号 + 数据出处 erp_sale_return")
    void testSaleReturnQuery() {
        when(bizMapper.saleReturnRecent()).thenReturn(List.of(Map.of(
                "退货单号", "XSTH20261202000001", "客户", "特斯拉", "商品数量", 2, "状态", 20, "已关闭", 1)));

        AiBizDataQueryService.BizQueryResult result = service.query("销售退货单有哪些", USER_ID);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("XSTH20261202000001"));
        assertTrue(result.text().contains("数据出处：只读 SQL · erp_sale_return"));
    }

    @Test
    @DisplayName("退款问答：返回退款单号 + 数据出处 erp_sale_refund")
    void testSaleRefundQuery() {
        when(bizMapper.saleRefundRecent()).thenReturn(List.of(Map.of(
                "退款单号", "TKD20261202000001", "退货单号", "XSTH20261202000001", "状态", 1)));

        AiBizDataQueryService.BizQueryResult result = service.query("退款进度如何", USER_ID);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("TKD20261202000001"));
        assertTrue(result.text().contains("数据出处：只读 SQL · erp_sale_refund"));
    }

    @Test
    @DisplayName("发票问答：返回发票号码 + 数据出处 erp_finance_invoice")
    void testSaleInvoiceQuery() {
        when(bizMapper.saleInvoiceRecent()).thenReturn(List.of(Map.of(
                "发票号码", "INV-OVERNIGHT-1", "单据号", "XSCK20261202000003", "状态", 0)));

        AiBizDataQueryService.BizQueryResult result = service.query("发票开票记录", USER_ID);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("INV-OVERNIGHT-1"));
        assertTrue(result.text().contains("数据出处：只读 SQL · erp_finance_invoice"));
    }

    @Test
    @DisplayName("订单问答（默认子意图）：保留状态分布与订单号 + 出处 erp_sale_order")
    void testSaleOrderDefaultQuery() {
        when(bizMapper.saleCountByStatus()).thenReturn(List.of(Map.of("status", 20, "cnt", 3)));
        when(bizMapper.saleRecent()).thenReturn(List.of(Map.of(
                "销售单号", "XSDD20261202000003", "客户", "特斯拉", "商品数量", 10, "status", 20)));

        AiBizDataQueryService.BizQueryResult result = service.query("销售订单情况", USER_ID);

        assertEquals(AiBizDataQueryService.Type.DATA, result.type());
        assertTrue(result.text().contains("XSDD20261202000003"));
        assertTrue(result.text().contains("数据出处：只读 SQL · erp_sale_order"));
    }

    @Test
    @DisplayName("部门矩阵：人力资源部问销售出库 → 越权拒绝，不执行查询")
    void testDeniedDept() {
        Long hrDeptId = 20023L;
        DeptRespDTO hr = new DeptRespDTO();
        hr.setId(hrDeptId);
        hr.setName("人力资源部");
        when(deptApi.getDept(hrDeptId)).thenReturn(hr);
        AdminUserRespDTO hrUser = new AdminUserRespDTO();
        hrUser.setId(USER_ID);
        hrUser.setNickname("张伟");
        hrUser.setDeptId(hrDeptId);
        when(adminUserApi.getUser(USER_ID)).thenReturn(hrUser);

        AiBizDataQueryService.BizQueryResult result = service.query("销售出库", USER_ID);

        assertEquals(AiBizDataQueryService.Type.DENY, result.type());
        assertTrue(result.text().contains("业务上下游"));
    }

}