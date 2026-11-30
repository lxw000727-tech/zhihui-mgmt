package cn.iocoder.yudao.module.mes.dal.mysql.wm.itemreceipt;

import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.mes.controller.admin.wm.itemreceipt.vo.MesWmItemReceiptPageReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.itemreceipt.MesWmItemReceiptDO;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link MesWmItemReceiptMapper#selectPage(MesWmItemReceiptPageReqVO)} 的单元测试（批 A1：keyword / status / 排序）
 *
 * <p>keyword 覆盖：入库单编码 code、采购订单号 purchase_order_code（不含 name）。
 * 期望顺序（create_time desc, id desc）：2003, 2002, 2001, 2004。</p>
 */
public class MesWmItemReceiptMapperTest extends BaseDbUnitTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 30, 10, 0, 0);
    private static final List<Long> ALL_ORDERED = List.of(2003L, 2002L, 2001L, 2004L);

    @Resource
    private MesWmItemReceiptMapper itemReceiptMapper;

    @BeforeEach
    public void setUp() {
        insert(2001L, "IR2026113000001", "钢板入库单", "CGDD20261130000003", 3, T);
        insert(2002L, "IR2026113000002", "电机入库单", "CGDD20261130000004", 0, T);
        insert(2003L, "IR2026113000003", "含百分号入库单", "CG%X", 3, T.plusHours(1));
        insert(2004L, "IR2026113000004", "普通入库单", "CGDD20261130000005", 4, T.minusHours(1));
    }

    @ParameterizedTest(name = "keyword=[{0}]")
    @ValueSource(strings = {"", "   ", "\t"})
    @DisplayName("keyword：空串 / 纯空白 → 不加条件")
    void testKeyword_blank(String keyword) {
        assertEquals(ALL_ORDERED, ids(itemReceiptMapper.selectPage(req(keyword, null, null, 20))));
    }

    @Test
    @DisplayName("keyword：命中入库单编码 / 采购订单号；未命中返回 0")
    void testKeyword_hit() {
        assertEquals(ALL_ORDERED, ids(itemReceiptMapper.selectPage(req("IR202611300000", null, null, 20))));
        assertEquals(List.of(2001L), ids(itemReceiptMapper.selectPage(req("CGDD20261130000003", null, null, 20))));
        // name 不在覆盖范围
        assertEquals(0, itemReceiptMapper.selectPage(req("钢板", null, null, 20)).getTotal());
        assertEquals(0, itemReceiptMapper.selectPage(req("NOT-EXIST", null, null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：输入 % 不返回全表，只命中字面含 % 的行；与 status AND")
    void testKeyword_percentIsLiteral() {
        assertEquals(List.of(2003L), ids(itemReceiptMapper.selectPage(req("%", null, null, 20))));
        assertEquals(0, itemReceiptMapper.selectPage(req("_", null, null, 20)).getTotal());
        // keyword 与 status AND
        assertEquals(List.of(2003L), ids(itemReceiptMapper.selectPage(req("%", null, 3, 20))));
        assertEquals(0, itemReceiptMapper.selectPage(req("%", null, 0, 20)).getTotal());
    }

    @Test
    @DisplayName("status 筛选：取值与字典 mes_wm_item_receipt_status 一致")
    void testStatusFilter() {
        assertEquals(List.of(2003L, 2001L), ids(itemReceiptMapper.selectPage(req(null, null, 3, 20))));
        assertEquals(List.of(2002L), ids(itemReceiptMapper.selectPage(req(null, null, 0, 20))));
        assertEquals(List.of(2004L), ids(itemReceiptMapper.selectPage(req(null, null, 4, 20))));
        assertEquals(0, itemReceiptMapper.selectPage(req(null, null, 1, 20)).getTotal());
    }

    @Test
    @DisplayName("高级参数 purchaseOrderCode：独立 LIKE；空串不生效")
    void testPurchaseOrderCode() {
        assertEquals(List.of(2003L, 2002L, 2001L, 2004L), ids(itemReceiptMapper.selectPage(req(null, "CG", null, 20))));
        assertEquals(List.of(2002L, 2001L, 2004L), ids(itemReceiptMapper.selectPage(req(null, "CGDD", null, 20))));
        assertEquals(List.of(2003L), ids(itemReceiptMapper.selectPage(req(null, "CG%X", null, 20))));
        assertEquals(ALL_ORDERED, ids(itemReceiptMapper.selectPage(req(null, "", null, 20))));
    }

    @Test
    @DisplayName("排序：createTime 倒序，相同按 id 倒序；连续分页不重不漏")
    void testSortStableAndPaging() {
        assertEquals(ALL_ORDERED, ids(itemReceiptMapper.selectPage(req(null, null, null, 20))));
        List<Long> paged = new ArrayList<>();
        for (int pageNo = 1; pageNo <= 2; pageNo++) {
            MesWmItemReceiptPageReqVO pageReq = req(null, null, null, 2);
            pageReq.setPageNo(pageNo);
            paged.addAll(ids(itemReceiptMapper.selectPage(pageReq)));
        }
        assertEquals(ALL_ORDERED, paged);
        assertEquals(4, new HashSet<>(paged).size());
    }

    private MesWmItemReceiptPageReqVO req(String keyword, String purchaseOrderCode, Integer status, Integer pageSize) {
        MesWmItemReceiptPageReqVO reqVO = new MesWmItemReceiptPageReqVO();
        reqVO.setKeyword(keyword);
        reqVO.setPurchaseOrderCode(purchaseOrderCode);
        reqVO.setStatus(status);
        if (pageSize != null) {
            reqVO.setPageSize(pageSize);
        }
        return reqVO;
    }

    private List<Long> ids(cn.iocoder.yudao.framework.common.pojo.PageResult<MesWmItemReceiptDO> result) {
        return result.getList().stream().map(MesWmItemReceiptDO::getId).toList();
    }

    private void insert(Long id, String code, String name, String purchaseOrderCode, Integer status,
                        LocalDateTime createTime) {
        MesWmItemReceiptDO receipt = new MesWmItemReceiptDO();
        receipt.setId(id).setCode(code).setName(name).setPurchaseOrderCode(purchaseOrderCode).setStatus(status)
                .setReceiptDate(T.plusDays(id % 10)).setCreateTime(createTime);
        receipt.setDeleted(false);
        itemReceiptMapper.insert(receipt);
    }

}
