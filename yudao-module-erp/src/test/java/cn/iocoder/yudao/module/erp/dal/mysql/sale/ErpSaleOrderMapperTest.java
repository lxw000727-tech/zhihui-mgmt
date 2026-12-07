package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link ErpSaleOrderMapper#selectPage(ErpSaleOrderPageReqVO)} 的单元测试（批 A1：keyword 联表客户名称 / 排序）
 *
 * <p>keyword 覆盖：订单号 no、客户名称 erp_customer.name（LEFT JOIN，别名 t1）。
 * 期望顺序（create_time desc, id desc）：O3, O2, O1, O4（O1 先插、O2 后插且 createTime 相同）。</p>
 */
public class ErpSaleOrderMapperTest extends BaseDbUnitTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 30, 10, 0, 0);

    @Resource
    private ErpSaleOrderMapper saleOrderMapper;
    @Resource
    private ErpCustomerMapper customerMapper;
    @Resource
    private DataSource dataSource;

    private Long topCustomer;
    private Long percentCustomer;
    private Long o1;
    private Long o2;
    private Long o3;
    private Long o4;

    @BeforeEach
    public void setUp() {
        topCustomer = insertCustomer("智慧管理平台集团");
        percentCustomer = insertCustomer("含%客户");
        // 测试库 id 为自增，按插入顺序递增
        o1 = insertOrder("XSDD20261130000004", topCustomer, 20, T);
        o2 = insertOrder("XSDD20261130000005", percentCustomer, 10, T);
        o3 = insertOrder("XSDD2026113000000%6", topCustomer, 20, T.plusHours(1));
        o4 = insertOrder("XSDD20261130000007", null, 10, T.minusHours(1));
    }

    @Test
    @DisplayName("排序：createTime 倒序，相同按 id 倒序；连续分页不重不漏")
    void testSortStableAndPaging() {
        List<Long> expected = List.of(o3, o2, o1, o4);
        assertEquals(expected, ids(saleOrderMapper.selectPage(req(null, null, 20))));
        List<Long> paged = new ArrayList<>();
        for (int pageNo = 1; pageNo <= 2; pageNo++) {
            ErpSaleOrderPageReqVO pageReq = req(null, null, 2);
            pageReq.setPageNo(pageNo);
            paged.addAll(ids(saleOrderMapper.selectPage(pageReq)));
        }
        assertEquals(expected, paged);
    }

    @ParameterizedTest(name = "keyword=[{0}]")
    @ValueSource(strings = {"", "   "})
    @DisplayName("keyword：空串 / 纯空白 → 不加条件")
    void testKeyword_blank(String keyword) {
        assertEquals(4, saleOrderMapper.selectPage(req(keyword, null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：命中订单号 no / 客户名称（联表 erp_customer）")
    void testKeyword_hit() {
        // 订单号：四张全部命中（O3 的单号含字面 %，但前缀匹配）
        assertEquals(List.of(o3, o2, o1, o4), ids(saleOrderMapper.selectPage(req("XSDD202611300000", null, 20))));
        assertEquals(List.of(o1), ids(saleOrderMapper.selectPage(req("XSDD20261130000004", null, 20))));
        // 客户名称（需 LEFT JOIN erp_customer）
        assertEquals(List.of(o3, o1), ids(saleOrderMapper.selectPage(req("智慧管理平台", null, 20))));
        assertEquals(List.of(o2), ids(saleOrderMapper.selectPage(req("客户", null, 20))));
        // 未命中
        assertEquals(0, saleOrderMapper.selectPage(req("不存在的客户", null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：输入 % 不返回全表，只命中 no / 客户名称字面含 % 的行；_ 也按字面")
    void testKeyword_percentIsLiteral() {
        // 字面含 %：O3（单号）与 O2（客户名称「含%客户」）
        assertEquals(List.of(o3, o2), ids(saleOrderMapper.selectPage(req("%", null, 20))));
        assertEquals(0, saleOrderMapper.selectPage(req("_", null, 20)).getTotal());
        assertEquals(List.of(o2), ids(saleOrderMapper.selectPage(req("含%", null, 20))));
    }

    @Test
    @DisplayName("keyword：OR 组括号包裹，与 status / no 等既有条件 AND")
    void testKeyword_andWithExisting() {
        assertEquals(List.of(o3, o1), ids(saleOrderMapper.selectPage(req("智慧管理平台", 20, 20))));
        assertEquals(0, saleOrderMapper.selectPage(req("智慧管理平台", 10, 20)).getTotal());
        // 既有 no 参数仍独立生效（与 keyword AND）
        ErpSaleOrderPageReqVO reqVO = req("智慧管理平台", 20, 20);
        reqVO.setNo("XSDD20261130000004");
        assertEquals(List.of(o1), ids(saleOrderMapper.selectPage(reqVO)));
    }

    @Test
    @DisplayName("客户名称：客户已逻辑删除 → 不参与匹配；主行仍在")
    void testCustomerLogicDeleted() {
        assertEquals(List.of(o2), ids(saleOrderMapper.selectPage(req("客户", null, 20))));
        new JdbcTemplate(dataSource).update("UPDATE erp_customer SET deleted = TRUE WHERE id = ?", percentCustomer);
        assertEquals(List.of(), ids(saleOrderMapper.selectPage(req("含%客户", null, 20))));
        assertEquals(4, saleOrderMapper.selectPage(req(null, null, 20)).getTotal());
        // 客户被删后，按订单号仍能搜到 O2
        assertEquals(List.of(o2), ids(saleOrderMapper.selectPage(req("XSDD20261130000005", null, 20))));
    }

    private ErpSaleOrderPageReqVO req(String keyword, Integer status, Integer pageSize) {
        ErpSaleOrderPageReqVO reqVO = new ErpSaleOrderPageReqVO();
        reqVO.setKeyword(keyword);
        reqVO.setStatus(status);
        if (pageSize != null) {
            reqVO.setPageSize(pageSize);
        }
        return reqVO;
    }

    private List<Long> ids(PageResult<ErpSaleOrderDO> result) {
        return result.getList().stream().map(ErpSaleOrderDO::getId).toList();
    }

    private Long insertCustomer(String name) {
        ErpCustomerDO customer = new ErpCustomerDO();
        customer.setName(name);
        customer.setDeleted(false);
        customerMapper.insert(customer);
        return customer.getId();
    }

    private Long insertOrder(String no, Long customerId, Integer status, LocalDateTime createTime) {
        ErpSaleOrderDO order = new ErpSaleOrderDO();
        order.setNo(no).setCustomerId(customerId).setStatus(status).setCreateTime(createTime);
        order.setDeleted(false);
        saleOrderMapper.insert(order);
        return order.getId();
    }

}
