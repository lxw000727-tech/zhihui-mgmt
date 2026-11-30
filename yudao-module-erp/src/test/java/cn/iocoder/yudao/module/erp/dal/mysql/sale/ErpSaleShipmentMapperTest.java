package cn.iocoder.yudao.module.erp.dal.mysql.sale;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link ErpSaleShipmentMapper#selectPage(ErpSaleShipmentPageReqVO)} 的单元测试
 * （批 A1：keyword 三字段 OR 组 / createTime 范围 / 排序；D5 四组边界）
 *
 * <p>期望顺序（create_time desc, id desc）：S3, S2, S1, S4。</p>
 */
public class ErpSaleShipmentMapperTest extends BaseDbUnitTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 30, 10, 0, 0);

    @Resource
    private ErpSaleShipmentMapper shipmentMapper;

    private Long s1;
    private Long s2;
    private Long s3;
    private Long s4;

    @BeforeEach
    public void setUp() {
        s1 = insert("FY20261130000004", "XSCK20261130000005", "XSDD20261130000004", 3, T);
        s2 = insert("FY20261130000005", "XSCK20261130000006", "XSDD20261130000005", 2, T);
        s3 = insert("FY2026113000000%6", null, "XSDD20261130000006", 3, T.plusHours(1));
        s4 = insert("FY20261130000007", "XSCK20261130000009", null, 0, T.minusHours(1));
    }

    @Test
    @DisplayName("排序：createTime 倒序，相同按 id 倒序；连续分页不重不漏")
    void testSortStableAndPaging() {
        List<Long> expected = List.of(s3, s2, s1, s4);
        assertEquals(expected, ids(shipmentMapper.selectPage(req(null, null, 20))));
        List<Long> paged = new ArrayList<>();
        for (int pageNo = 1; pageNo <= 2; pageNo++) {
            ErpSaleShipmentPageReqVO pageReq = req(null, null, 2);
            pageReq.setPageNo(pageNo);
            paged.addAll(ids(shipmentMapper.selectPage(pageReq)));
        }
        assertEquals(expected, paged);
    }

    @ParameterizedTest(name = "keyword=[{0}]")
    @ValueSource(strings = {"", "   "})
    @DisplayName("keyword：空串 / 纯空白 → 不加条件")
    void testKeyword_blank(String keyword) {
        assertEquals(4, shipmentMapper.selectPage(req(keyword, null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：命中发运单号 no / 销售出库单号 outNo / 销售订单号 orderNo 三字段之一")
    void testKeyword_hit() {
        assertEquals(List.of(s3, s2, s1, s4), ids(shipmentMapper.selectPage(req("FY202611300000", null, 20))));
        assertEquals(List.of(s1), ids(shipmentMapper.selectPage(req("XSCK20261130000005", null, 20))));
        assertEquals(List.of(s3), ids(shipmentMapper.selectPage(req("XSDD20261130000006", null, 20))));
        assertEquals(0, shipmentMapper.selectPage(req("NOT-EXIST", null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：输入 % 不返回全表，只命中字面含 % 的行；与 status AND")
    void testKeyword_percentIsLiteral() {
        assertEquals(List.of(s3), ids(shipmentMapper.selectPage(req("%", null, 20))));
        assertEquals(0, shipmentMapper.selectPage(req("_", null, 20)).getTotal());
        assertEquals(List.of(s3, s1), ids(shipmentMapper.selectPage(req("FY202611300000", 3, 20))));
        assertEquals(List.of(s2), ids(shipmentMapper.selectPage(req("FY202611300000", 2, 20))));
    }

    @Test
    @DisplayName("D1 冻结：原 no / outNo / orderNo 三个独立参数保留、语义不变，并与 keyword AND")
    void testExistingParamsPreserved() {
        ErpSaleShipmentPageReqVO byNo = req(null, null, 20);
        byNo.setNo("FY20261130000005");
        assertEquals(List.of(s2), ids(shipmentMapper.selectPage(byNo)));
        ErpSaleShipmentPageReqVO byOutNo = req(null, null, 20);
        byOutNo.setOutNo("XSCK20261130000006");
        assertEquals(List.of(s2), ids(shipmentMapper.selectPage(byOutNo)));
        ErpSaleShipmentPageReqVO byOrderNo = req(null, null, 20);
        byOrderNo.setOrderNo("XSDD20261130000006");
        assertEquals(List.of(s3), ids(shipmentMapper.selectPage(byOrderNo)));
        // keyword 与独立参数 AND
        ErpSaleShipmentPageReqVO both = req("FY202611300000", null, 20);
        both.setOrderNo("XSDD20261130000006");
        assertEquals(List.of(s3), ids(shipmentMapper.selectPage(both)));
        // keyword 覆盖三字段但 no 独立参数收窄
        ErpSaleShipmentPageReqVO narrowed = req("XSDD202611300000", null, 20);
        narrowed.setNo("FY20261130000005");
        assertEquals(List.of(s2), ids(shipmentMapper.selectPage(narrowed)));
    }

    // ==================== D5：创建时间范围四组边界 ====================

    @Test
    @DisplayName("D5 [v] 单元素 → 下界 ge，不生成非法 BETWEEN")
    void testCreateTime_single() {
        LocalDateTime v = T.plusMinutes(30);
        assertEquals(List.of(s3), ids(shipmentMapper.selectPage(reqWithCreateTime(new LocalDateTime[]{v}))));
    }

    @Test
    @DisplayName("D5 [v, null] → 下界 ge")
    void testCreateTime_lowerOnly() {
        LocalDateTime v = T.plusMinutes(30);
        assertEquals(List.of(s3), ids(shipmentMapper.selectPage(reqWithCreateTime(new LocalDateTime[]{v, null}))));
    }

    @Test
    @DisplayName("D5 [null, v] → 上界 le")
    void testCreateTime_upperOnly() {
        LocalDateTime v = T.plusMinutes(30);
        // T+30min 以下：S2 / S1（T）与 S4（T-1h）
        assertEquals(List.of(s2, s1, s4), ids(shipmentMapper.selectPage(reqWithCreateTime(new LocalDateTime[]{null, v}))));
    }

    @Test
    @DisplayName("D5 空数组 → 不加条件；闭区间两端含边界")
    void testCreateTime_emptyAndClosedRange() {
        assertEquals(4, shipmentMapper.selectPage(reqWithCreateTime(new LocalDateTime[0])).getTotal());
        // [T, T+1h]：S3（T+1h）、S2 / S1（T）均含边界
        assertEquals(List.of(s3, s2, s1), ids(shipmentMapper.selectPage(reqWithCreateTime(new LocalDateTime[]{T, T.plusHours(1)}))));
        // 边界值本身命中（闭区间）
        assertEquals(List.of(s2, s1), ids(shipmentMapper.selectPage(reqWithCreateTime(new LocalDateTime[]{T, T}))));
    }

    private ErpSaleShipmentPageReqVO reqWithCreateTime(LocalDateTime[] createTime) {
        ErpSaleShipmentPageReqVO reqVO = req(null, null, 20);
        reqVO.setCreateTime(createTime);
        return reqVO;
    }

    private ErpSaleShipmentPageReqVO req(String keyword, Integer status, Integer pageSize) {
        ErpSaleShipmentPageReqVO reqVO = new ErpSaleShipmentPageReqVO();
        reqVO.setKeyword(keyword);
        reqVO.setStatus(status);
        if (pageSize != null) {
            reqVO.setPageSize(pageSize);
        }
        return reqVO;
    }

    private List<Long> ids(PageResult<ErpSaleShipmentDO> result) {
        return result.getList().stream().map(ErpSaleShipmentDO::getId).toList();
    }

    private Long insert(String no, String outNo, String orderNo, Integer status, LocalDateTime createTime) {
        ErpSaleShipmentDO shipment = new ErpSaleShipmentDO();
        shipment.setNo(no).setOutId(1L).setOutNo(outNo).setOrderNo(orderNo).setDeliveryMethod(1).setStatus(status)
                .setSignResult(0).setCreateTime(createTime);
        shipment.setDeleted(false);
        shipmentMapper.insert(shipment);
        return shipment.getId();
    }

}
