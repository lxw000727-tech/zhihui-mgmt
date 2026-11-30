package cn.iocoder.yudao.module.mes.dal.mysql.pro.workorder;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.mes.controller.admin.pro.workorder.vo.MesProWorkOrderPageReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.pro.workorder.MesProWorkOrderDO;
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
 * {@link MesProWorkOrderMapper#selectPage(MesProWorkOrderPageReqVO)} 的单元测试（批 A1：keyword / 排序；status 既有）
 *
 * <p>keyword 覆盖：工单编码 code、工单名称 name、来源单号 order_source_code。
 * 期望顺序（create_time desc, id desc）：3003, 3002, 3001, 3004。</p>
 */
public class MesProWorkOrderMapperTest extends BaseDbUnitTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 30, 10, 0, 0);
    private static final List<Long> ALL_ORDERED = List.of(3003L, 3002L, 3001L, 3004L);

    @Resource
    private MesProWorkOrderMapper workOrderMapper;

    @BeforeEach
    public void setUp() {
        insert(3001L, "WO2026113000001", "【销售订单】A柱吸音棉", "XSDD20261130000004", 4, T);
        insert(3002L, "WO2026113000002", "顶棚隔热垫", "XSDD20261130000005", 2, T);
        insert(3003L, "WO2026113000003", "含百分号工单", "WO%X", 2, T.plusHours(1));
        insert(3004L, "WO2026113000004", "普通工单", "XSDD20261130000006", 0, T.minusHours(1));
    }

    @ParameterizedTest(name = "keyword=[{0}]")
    @ValueSource(strings = {"", "   ", "\t"})
    @DisplayName("keyword：空串 / 纯空白 → 不加条件")
    void testKeyword_blank(String keyword) {
        assertEquals(ALL_ORDERED, ids(workOrderMapper.selectPage(req(keyword, null, 20))));
    }

    @Test
    @DisplayName("keyword：命中工单编码 / 工单名称 / 来源单号；未命中返回 0")
    void testKeyword_hit() {
        assertEquals(ALL_ORDERED, ids(workOrderMapper.selectPage(req("WO202611300000", null, 20))));
        assertEquals(List.of(3001L), ids(workOrderMapper.selectPage(req("XSDD20261130000004", null, 20))));
        // 名称命中
        assertEquals(List.of(3002L), ids(workOrderMapper.selectPage(req("顶棚隔热垫", null, 20))));
        assertEquals(0, workOrderMapper.selectPage(req("NOT-EXIST", null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：输入 % 不返回全表，只命中字面含 % 的行；与既有 status 条件 AND")
    void testKeyword_percentIsLiteral() {
        assertEquals(List.of(3003L), ids(workOrderMapper.selectPage(req("%", null, 20))));
        assertEquals(0, workOrderMapper.selectPage(req("_", null, 20)).getTotal());
        assertEquals(List.of(3003L), ids(workOrderMapper.selectPage(req("%", 2, 20))));
        assertEquals(0, workOrderMapper.selectPage(req("%", 4, 20)).getTotal());
    }

    @Test
    @DisplayName("status：既有参数行为不变")
    void testStatus() {
        assertEquals(List.of(3003L, 3002L), ids(workOrderMapper.selectPage(req(null, 2, 20))));
        assertEquals(List.of(3001L), ids(workOrderMapper.selectPage(req(null, 4, 20))));
    }

    @Test
    @DisplayName("排序：createTime 倒序，相同按 id 倒序；连续分页不重不漏")
    void testSortStableAndPaging() {
        assertEquals(ALL_ORDERED, ids(workOrderMapper.selectPage(req(null, null, 20))));
        List<Long> paged = new ArrayList<>();
        for (int pageNo = 1; pageNo <= 2; pageNo++) {
            MesProWorkOrderPageReqVO pageReq = req(null, null, 2);
            pageReq.setPageNo(pageNo);
            paged.addAll(ids(workOrderMapper.selectPage(pageReq)));
        }
        assertEquals(ALL_ORDERED, paged);
        assertEquals(4, new HashSet<>(paged).size());
    }

    private MesProWorkOrderPageReqVO req(String keyword, Integer status, Integer pageSize) {
        MesProWorkOrderPageReqVO reqVO = new MesProWorkOrderPageReqVO();
        reqVO.setKeyword(keyword);
        reqVO.setStatus(status);
        if (pageSize != null) {
            reqVO.setPageSize(pageSize);
        }
        return reqVO;
    }

    private List<Long> ids(PageResult<MesProWorkOrderDO> result) {
        return result.getList().stream().map(MesProWorkOrderDO::getId).toList();
    }

    private void insert(Long id, String code, String name, String orderSourceCode, Integer status,
                        LocalDateTime createTime) {
        MesProWorkOrderDO workOrder = new MesProWorkOrderDO();
        workOrder.setId(id).setCode(code).setName(name).setOrderSourceCode(orderSourceCode).setOrderSourceType(1)
                .setStatus(status).setCreateTime(createTime);
        workOrder.setDeleted(false);
        workOrderMapper.insert(workOrder);
    }

}
