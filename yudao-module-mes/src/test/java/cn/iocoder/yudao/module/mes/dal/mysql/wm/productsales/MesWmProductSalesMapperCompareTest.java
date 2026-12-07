package cn.iocoder.yudao.module.mes.dal.mysql.wm.productsales;

import cn.hutool.json.JSONUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.mes.controller.admin.wm.productsales.vo.MesWmProductSalesPageReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.salesnotice.MesWmSalesNoticeDO;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.salesnotice.MesWmSalesNoticeMapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 销售出库 Mapper 改 MPJ 前后对照（批 A1 / D2③ b）：固定种子 + 固定参数组，各自跑一遍，比对 total / 首页首行 id / 各页 id。
 *
 * <p>本测试自身不做 before/after 断言，只把结果落到 JSON（路径由 -Da1.compare.out 指定），由两份文件逐项 diff。
 * 种子数据的 createTime 随 id 单调递增，使「orderByDesc(id)」与「orderByDesc(createTime, id)」排序结果一致，
 * 对照只反映 MPJ 改造是否改变了行集（放大 / 丢行），不受 G2 排序调整干扰。</p>
 */
public class MesWmProductSalesMapperCompareTest extends BaseDbUnitTest {

    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 11, 30, 10, 0, 0);

    @Resource
    private MesWmProductSalesMapper productSalesMapper;
    @Resource
    private MesWmSalesNoticeMapper salesNoticeMapper;

    @BeforeEach
    public void setUp() {
        insertNotice(9001L, "XSFH20261130000001");
        insertNotice(9002L, "XSFH20261130000002");
        insertNotice(9003L, "XSFH20261130000003");
        // id 递增，createTime 同步递增；notice 9001 被两张单引用（N:1）
        insertSales(1001L, "PS2026113000001", "成品出库-智慧管理平台", 9001L, "XSCK20261130000005", 11L, 4, 0);
        insertSales(1002L, "PS2026113000002", "半成品出库-奇瑞", 9002L, "XSCK20261130000006", 12L, 2, 1);
        insertSales(1003L, "PS2026113000003", "成品出库-无通知", null, null, 11L, 0, 2);
        insertSales(1004L, "PS2026113000004", "原材料出库-宝钢", 9001L, "XSCK20261130000007", 13L, 2, 3);
        insertSales(1005L, "PS2026113000005", "成品出库-特殊%!_字符", 9003L, "XSCK20261130000008", 12L, 4, 4);
    }

    @Test
    public void compare() throws Exception {
        Map<String, MesWmProductSalesPageReqVO> sets = new LinkedHashMap<>();
        sets.put("无过滤", params(null, null, null, null, null, null));
        sets.put("status=2", params(2, null, null, null, null, null));
        sets.put("status=4", params(4, null, null, null, null, null));
        sets.put("code=PS", params(null, "PS", null, null, null, null));
        sets.put("name=出库", params(null, null, "出库", null, null, null));
        sets.put("salesOrderCode=SO", params(null, null, null, "SO", null, null));
        sets.put("clientId=11", params(null, null, null, null, 11L, null));
        sets.put("shipmentDate 区间", params(null, null, null, null, null,
                new LocalDateTime[]{LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2026, 12, 31, 23, 59, 59)}));
        sets.put("shipmentDate 仅下界", params(null, null, null, null, null,
                new LocalDateTime[]{LocalDateTime.of(2026, 11, 30, 10, 0, 2), null}));

        Map<String, Object> result = new LinkedHashMap<>();
        sets.forEach((label, reqVO) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            // 全量（一次取完）
            reqVO.setPageNo(1);
            reqVO.setPageSize(20);
            PageResult<MesWmProductSalesDO> all = productSalesMapper.selectPage(reqVO);
            row.put("total", all.getTotal());
            row.put("firstId", all.getList().isEmpty() ? null : all.getList().get(0).getId());
            row.put("allIds", ids(all.getList()));
            // 连续分页 pageSize=2
            List<List<Long>> pages = new ArrayList<>();
            for (int pageNo = 1; pageNo <= 3; pageNo++) {
                reqVO.setPageNo(pageNo);
                reqVO.setPageSize(2);
                pages.add(ids(productSalesMapper.selectPage(reqVO).getList()));
            }
            row.put("pagesSize2", pages);
            result.put(label, row);
        });

        String out = System.getProperty("a1.compare.out", "target/a1-productsales-compare.json");
        Path path = Paths.get(out).toAbsolutePath();
        Files.createDirectories(path.getParent());
        Files.writeString(path, JSONUtil.toJsonPrettyStr(result), StandardCharsets.UTF_8);
        System.out.println("[A1-COMPARE] written -> " + path);
        System.out.println(JSONUtil.toJsonPrettyStr(result));
    }

    private MesWmProductSalesPageReqVO params(Integer status, String code, String name, String salesOrderCode,
                                               Long clientId, LocalDateTime[] shipmentDate) {
        MesWmProductSalesPageReqVO reqVO = new MesWmProductSalesPageReqVO();
        reqVO.setStatus(status);
        reqVO.setCode(code);
        reqVO.setName(name);
        reqVO.setSalesOrderCode(salesOrderCode);
        reqVO.setClientId(clientId);
        reqVO.setShipmentDate(shipmentDate);
        return reqVO;
    }

    private List<Long> ids(List<MesWmProductSalesDO> list) {
        return list.stream().map(MesWmProductSalesDO::getId).toList();
    }

    private void insertNotice(Long id, String code) {
        MesWmSalesNoticeDO notice = new MesWmSalesNoticeDO();
        notice.setId(id).setCode(code).setName("通知" + code).setStatus(2);
        notice.setDeleted(false);
        salesNoticeMapper.insert(notice);
    }

    private void insertSales(Long id, String code, String name, Long noticeId, String erpOutNo, Long clientId,
                             Integer status, int minutes) {
        MesWmProductSalesDO sales = new MesWmProductSalesDO();
        sales.setId(id).setCode(code).setName(name).setNoticeId(noticeId).setErpOutNo(erpOutNo)
                .setClientId(clientId).setStatus(status)
                .setSalesOrderCode("SO20261130000" + (id % 10))
                .setSalesDate(BASE_TIME.plusDays(id % 10))
                .setCreateTime(BASE_TIME.plusMinutes(minutes));
        sales.setDeleted(false);
        productSalesMapper.insert(sales);
    }

}
