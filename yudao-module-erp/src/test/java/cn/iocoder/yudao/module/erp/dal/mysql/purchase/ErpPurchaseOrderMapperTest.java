package cn.iocoder.yudao.module.erp.dal.mysql.purchase;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.purchase.vo.order.ErpPurchaseOrderPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpSupplierDO;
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
 * {@link ErpPurchaseOrderMapper#selectPage(ErpPurchaseOrderPageReqVO)} 的单元测试（批 A1：keyword 联表供应商名称 / 排序）
 *
 * <p>keyword 覆盖：订单号 no、供应商名称 erp_supplier.name（LEFT JOIN，别名 t1）。
 * 期望顺序（create_time desc, id desc）：P3, P2, P1, P4。</p>
 */
public class ErpPurchaseOrderMapperTest extends BaseDbUnitTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 30, 10, 0, 0);

    @Resource
    private ErpPurchaseOrderMapper purchaseOrderMapper;
    @Resource
    private ErpSupplierMapper supplierMapper;
    @Resource
    private DataSource dataSource;

    private Long baosteel;
    private Long percentSupplier;
    private Long p1;
    private Long p2;
    private Long p3;
    private Long p4;

    @BeforeEach
    public void setUp() {
        baosteel = insertSupplier("宝钢股份");
        percentSupplier = insertSupplier("含%供应商");
        p1 = insertOrder("CGDD20261130000003", baosteel, 20, T);
        p2 = insertOrder("CGDD20261130000004", percentSupplier, 10, T);
        p3 = insertOrder("CGDD2026113000000%5", baosteel, 20, T.plusHours(1));
        p4 = insertOrder("CGDD20261130000006", null, 10, T.minusHours(1));
    }

    @Test
    @DisplayName("排序：createTime 倒序，相同按 id 倒序；连续分页不重不漏")
    void testSortStableAndPaging() {
        List<Long> expected = List.of(p3, p2, p1, p4);
        assertEquals(expected, ids(purchaseOrderMapper.selectPage(req(null, null, 20))));
        List<Long> paged = new ArrayList<>();
        for (int pageNo = 1; pageNo <= 2; pageNo++) {
            ErpPurchaseOrderPageReqVO pageReq = req(null, null, 2);
            pageReq.setPageNo(pageNo);
            paged.addAll(ids(purchaseOrderMapper.selectPage(pageReq)));
        }
        assertEquals(expected, paged);
    }

    @ParameterizedTest(name = "keyword=[{0}]")
    @ValueSource(strings = {"", "   "})
    @DisplayName("keyword：空串 / 纯空白 → 不加条件")
    void testKeyword_blank(String keyword) {
        assertEquals(4, purchaseOrderMapper.selectPage(req(keyword, null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：命中订单号 no / 供应商名称（联表 erp_supplier）")
    void testKeyword_hit() {
        assertEquals(List.of(p3, p2, p1, p4), ids(purchaseOrderMapper.selectPage(req("CGDD202611300000", null, 20))));
        assertEquals(List.of(p1), ids(purchaseOrderMapper.selectPage(req("CGDD20261130000003", null, 20))));
        assertEquals(List.of(p3, p1), ids(purchaseOrderMapper.selectPage(req("宝钢", null, 20))));
        assertEquals(List.of(p2), ids(purchaseOrderMapper.selectPage(req("供应商", null, 20))));
        assertEquals(0, purchaseOrderMapper.selectPage(req("不存在的供应商", null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：输入 % 不返回全表，只命中 no / 供应商名称字面含 % 的行；_ 也按字面")
    void testKeyword_percentIsLiteral() {
        assertEquals(List.of(p3, p2), ids(purchaseOrderMapper.selectPage(req("%", null, 20))));
        assertEquals(0, purchaseOrderMapper.selectPage(req("_", null, 20)).getTotal());
        assertEquals(List.of(p2), ids(purchaseOrderMapper.selectPage(req("含%", null, 20))));
    }

    @Test
    @DisplayName("keyword：OR 组括号包裹，与 status 既有条件 AND")
    void testKeyword_andWithStatus() {
        assertEquals(List.of(p3, p1), ids(purchaseOrderMapper.selectPage(req("宝钢", 20, 20))));
        assertEquals(0, purchaseOrderMapper.selectPage(req("宝钢", 10, 20)).getTotal());
    }

    @Test
    @DisplayName("供应商名称：供应商已逻辑删除 → 不参与匹配；主行仍在")
    void testSupplierLogicDeleted() {
        assertEquals(List.of(p2), ids(purchaseOrderMapper.selectPage(req("供应商", null, 20))));
        new JdbcTemplate(dataSource).update("UPDATE erp_supplier SET deleted = TRUE WHERE id = ?", percentSupplier);
        assertEquals(List.of(), ids(purchaseOrderMapper.selectPage(req("含%供应商", null, 20))));
        assertEquals(4, purchaseOrderMapper.selectPage(req(null, null, 20)).getTotal());
        assertEquals(List.of(p2), ids(purchaseOrderMapper.selectPage(req("CGDD20261130000004", null, 20))));
    }

    private ErpPurchaseOrderPageReqVO req(String keyword, Integer status, Integer pageSize) {
        ErpPurchaseOrderPageReqVO reqVO = new ErpPurchaseOrderPageReqVO();
        reqVO.setKeyword(keyword);
        reqVO.setStatus(status);
        if (pageSize != null) {
            reqVO.setPageSize(pageSize);
        }
        return reqVO;
    }

    private List<Long> ids(PageResult<ErpPurchaseOrderDO> result) {
        return result.getList().stream().map(ErpPurchaseOrderDO::getId).toList();
    }

    private Long insertSupplier(String name) {
        ErpSupplierDO supplier = new ErpSupplierDO();
        supplier.setName(name);
        supplier.setDeleted(false);
        supplierMapper.insert(supplier);
        return supplier.getId();
    }

    private Long insertOrder(String no, Long supplierId, Integer status, LocalDateTime createTime) {
        ErpPurchaseOrderDO order = new ErpPurchaseOrderDO();
        order.setNo(no).setSupplierId(supplierId).setStatus(status).setCreateTime(createTime);
        order.setDeleted(false);
        purchaseOrderMapper.insert(order);
        return order.getId();
    }

}
