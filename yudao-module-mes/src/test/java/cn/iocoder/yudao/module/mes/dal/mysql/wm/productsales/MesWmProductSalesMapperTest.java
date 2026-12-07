package cn.iocoder.yudao.module.mes.dal.mysql.wm.productsales;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.query.MPJLambdaWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.util.MyBatisUtils;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.mes.controller.admin.wm.productsales.vo.MesWmProductSalesPageReqVO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.salesnotice.MesWmSalesNoticeDO;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.salesnotice.MesWmSalesNoticeMapper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.InnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import jakarta.annotation.Resource;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link MesWmProductSalesMapper#selectPage(MesWmProductSalesPageReqVO)} 的单元测试
 * （批 A1：销售出库改 MPJ 联表 + keyword；D2③ 四条硬证据 a/b(见 CompareTest)/c/d）
 *
 * <p>keyword 覆盖字段：出库单号 code、ERP 出库单号 erp_out_no、发货通知单号 notice.code（不含 name）。</p>
 *
 * <p>种子：通知 9001/9002/9003；出库单 1001–1006。</p>
 * <ul>
 *   <li>createTime：1004 最晚(T+1h)；1001/1002/1005/1006 相同(T)；1003 最早(T-1h)</li>
 *   <li>期望顺序（create_time desc, id desc）：1004, 1006, 1005, 1002, 1001, 1003</li>
 *   <li>1005 的 ERP 出库单号为 "XSCK%_!X"，用来验证 %/_/! 按字面匹配</li>
 * </ul>
 */
public class MesWmProductSalesMapperTest extends BaseDbUnitTest {

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 30, 10, 0, 0);
    private static final List<Long> ALL_ORDERED = List.of(1004L, 1006L, 1005L, 1002L, 1001L, 1003L);

    @Resource
    private MesWmProductSalesMapper productSalesMapper;
    @Resource
    private MesWmSalesNoticeMapper salesNoticeMapper;
    @Resource
    private MybatisPlusInterceptor mybatisPlusInterceptor;
    @Resource
    private DataSource dataSource;

    @BeforeEach
    public void setUp() {
        insertNotice(9001L, "XSFH20261130000001", 0L);
        insertNotice(9002L, "XSFH20261130000002", 0L);
        insertNotice(9003L, "XSFH20261130000003", 0L);
        insertSales(1001L, "PS2026113000001", "成品出库-智慧管理平台", 9001L, "XSCK20261130000005", 4, T);
        insertSales(1002L, "PS2026113000002", "半成品出库-奇瑞", 9002L, "XSCK20261130000006", 2, T);
        insertSales(1003L, "PS2026113000003", "成品出库-无通知", null, null, 0, T.minusHours(1));
        insertSales(1004L, "PS2026113000004", "原材料出库-宝钢", 9001L, "XSCK20261130000007", 2, T.plusHours(1));
        insertSales(1005L, "PS2026113000005", "特殊字符出库", 9003L, "XSCK%_!X", 4, T);
        insertSales(1006L, "PS2026113000006", "含百分号", 9001L, "XSCK%X", 4, T);
    }

    // ==================== D2③(a)：显式 select ====================

    @Test
    @DisplayName("(a) 显式 select：主表 t.*，通知表只取 t1.code AS notice_code；LEFT JOIN 且带副表逻辑删除")
    void testBuildPageQuery_explicitSelect() {
        MPJLambdaWrapperX<MesWmProductSalesDO> query = productSalesMapper.buildPageQuery(req(null, null, null, null, null));

        String select = query.getSqlSelect();
        String from = query.getFrom();
        System.out.println("[A1-SELECT] " + select);
        System.out.println("[A1-FROM] " + from);
        String compact = select.replace(" ", "");
        // 主表 selectAll：MPJ 渲染为逐列显式清单，每列都带主表别名 t.
        assertTrue(compact.matches("t\\.[a-z_]+(,t\\.[a-z_]+)*,t1\\.codeASnotice_code"),
                "主表必须显式 selectAll（全部主表列，别名 t），通知表只取 code 并 selectAs：" + select);
        assertTrue(compact.contains("t.id,t.code"), "主表列须包含 id、code：" + select);
        assertFalse(compact.replace("t1.codeASnotice_code", "").contains("t1."), "通知表不得选 code 以外的列：" + select);
        assertTrue(from.contains("LEFT JOIN mes_wm_sales_notice t1"), "必须是 LEFT JOIN 通知表：" + from);
        assertTrue(from.contains("t1.id = t.notice_id"), "关联条件 notice.id = sales.notice_id：" + from);
        assertTrue(from.contains("t1.deleted"), "副表逻辑删除条件须随 join 带上：" + from);
    }

    // ==================== keyword：空白 / 命中 / 未命中 ====================

    @ParameterizedTest(name = "keyword=[{0}]")
    @ValueSource(strings = {"", "   ", "\t "})
    @DisplayName("keyword：空串 / 纯空白 → 不加条件")
    void testKeyword_blank(String keyword) {
        assertEquals(ALL_ORDERED, ids(productSalesMapper.selectPage(req(keyword, null, null, null, 20))));
    }

    @Test
    @DisplayName("keyword：命中出库单号 / ERP 出库单号 / 发货通知单号三个字段之一；未命中返回 0")
    void testKeyword_hitThreeFields() {
        // 出库单号：全部命中
        assertEquals(ALL_ORDERED, ids(productSalesMapper.selectPage(req("PS202611300000", null, null, null, 20))));
        // ERP 出库单号：精确到一张
        assertEquals(List.of(1001L), ids(productSalesMapper.selectPage(req("XSCK20261130000005", null, null, null, 20))));
        // 发货通知单号：三张单共用通知 9001
        assertEquals(List.of(1004L, 1006L, 1001L),
                ids(productSalesMapper.selectPage(req("XSFH20261130000001", null, null, null, 20))));
        // 中文关键字：三个覆盖字段均不含「智慧管理平台」（name 不在覆盖范围）→ 未命中
        assertEquals(0, productSalesMapper.selectPage(req("智慧管理平台", null, null, null, 20)).getTotal());
        // 完全不存在
        assertEquals(0, productSalesMapper.selectPage(req("NOT-EXIST-999", null, null, null, 20)).getTotal());
    }

    @Test
    @DisplayName("keyword：输入 % 不返回全表，只命中字面含 % 的行")
    void testKeyword_percentIsLiteral() {
        assertEquals(6, productSalesMapper.selectPage(req(null, null, null, null, 20)).getTotal());
        // 覆盖字段中字面含 % 的只有 1005（XSCK%_!X）与 1006（XSCK%X）
        assertEquals(List.of(1006L, 1005L), ids(productSalesMapper.selectPage(req("%", null, null, null, 20))));
    }

    @Test
    @DisplayName("keyword：_ 与 ! 按字面匹配（转义符 ! 与 ESCAPE '!' 配套）")
    void testKeyword_underscoreAndBangAreLiteral() {
        assertEquals(List.of(1005L), ids(productSalesMapper.selectPage(req("_", null, null, null, 20))));
        assertEquals(List.of(1005L), ids(productSalesMapper.selectPage(req("!", null, null, null, 20))));
        // 组合字面：%_ / !X / %_!X
        assertEquals(List.of(1005L), ids(productSalesMapper.selectPage(req("%_", null, null, null, 20))));
        assertEquals(List.of(1005L), ids(productSalesMapper.selectPage(req("!X", null, null, null, 20))));
        assertEquals(List.of(1005L), ids(productSalesMapper.selectPage(req("%_!X", null, null, null, 20))));
    }

    @Test
    @DisplayName("keyword：OR 组括号包裹，与 status 条件 AND，不破坏既有条件")
    void testKeyword_andWithStatus() {
        // 通知 9001 的三张单：1001(status=4) / 1004(status=2) / 1006(status=4)
        assertEquals(List.of(1004L), ids(productSalesMapper.selectPage(req("XSFH20261130000001", null, null, 2, 20))));
        assertEquals(List.of(1006L, 1001L), ids(productSalesMapper.selectPage(req("XSFH20261130000001", null, null, 4, 20))));
        // status 单独用（既有能力不变）
        assertEquals(List.of(1006L, 1005L, 1001L), ids(productSalesMapper.selectPage(req(null, null, null, 4, 20))));
    }

    // ==================== 高级参数 erpOutNo / noticeCode ====================

    @Test
    @DisplayName("高级参数 erpOutNo、noticeCode 各自独立 LIKE 匹配；空串不生效")
    void testAdvancedParams() {
        assertEquals(List.of(1004L, 1006L, 1005L, 1002L, 1001L),
                ids(productSalesMapper.selectPage(req(null, "XSCK", null, null, 20))));
        assertEquals(List.of(1004L, 1006L, 1001L),
                ids(productSalesMapper.selectPage(req(null, null, "XSFH20261130000001", null, 20))));
        // 两者同时给：AND
        assertEquals(List.of(1004L, 1006L, 1001L),
                ids(productSalesMapper.selectPage(req(null, "XSCK", "XSFH20261130000001", null, 20))));
        // 空串不生效
        assertEquals(ALL_ORDERED, ids(productSalesMapper.selectPage(req("", "", "", null, 20))));
    }

    // ==================== D2③(c)：count 与 list 一致 ====================

    @Test
    @DisplayName("(c) 带 keyword 与 noticeCode 条件时，分页 total 与实际行数吻合（逐页取完不重不漏）")
    void testCountListConsistency() {
        String[][] cases = {
                {null, null}, {null, "XSFH20261130000001"},
                {"XSFH20261130000001", null}, {"XSCK20261130000005", null}, {"PS202611300000", null},
                {"%", null}, {"_", null}, {"智慧管理平台", null}, {"NOT-EXIST-999", null},
                {"XSCK", "XSFH20261130000001"}, {"XSFH20261130000003", "XSFH20261130000001"},
        };
        for (String[] c : cases) {
            String keyword = c[0];
            String noticeCode = c[1];
            String tag = "keyword=" + keyword + " noticeCode=" + noticeCode;

            // pageSize=1 逐页取完
            MesWmProductSalesPageReqVO pageReq = req(keyword, null, noticeCode, null, 1);
            pageReq.setPageNo(1);
            PageResult<MesWmProductSalesDO> first = productSalesMapper.selectPage(pageReq);
            long total = first.getTotal();
            List<Long> collected = new ArrayList<>(ids(first.getList()));
            for (int pageNo = 2; collected.size() < total && pageNo <= total + 1; pageNo++) {
                pageReq.setPageNo(pageNo);
                collected.addAll(ids(productSalesMapper.selectPage(pageReq).getList()));
            }
            assertEquals(total, collected.size(), tag + "：逐页取完的行数应等于 total");
            assertEquals(total, new HashSet<>(collected).size(), tag + "：逐页取完不应有重复");

            // 不分页（导出路径）与分页 total 一致
            assertEquals(total, productSalesMapper.selectPage(req(keyword, null, noticeCode, null, PageParam.PAGE_SIZE_NONE)).getList().size(),
                    tag + "：不分页行数应等于 total");
        }
    }

    // ==================== D2③(d)：逻辑删除与租户 ====================

    @Test
    @DisplayName("(d1) 通知单已逻辑删除：主行仍在、通知单号列为空、按通知单号搜不到")
    void testDeletedNotice() {
        new JdbcTemplate(dataSource).update("UPDATE mes_wm_sales_notice SET deleted = 1 WHERE id = 9002");

        // 主行仍在
        PageResult<MesWmProductSalesDO> all = productSalesMapper.selectPage(req(null, null, null, null, 20));
        assertEquals(6, all.getTotal());
        assertTrue(ids(all.getList()).contains(1002L));
        // selectAs 的通知单号列为空
        List<Map> maps = productSalesMapper.selectJoinList(Map.class,
                productSalesMapper.buildPageQuery(req(null, null, null, null, null))
                        .eq(MesWmProductSalesDO::getId, 1002L));
        assertEquals(1, maps.size());
        Object noticeCode = getIgnoreCase(maps.get(0), "notice_code");
        System.out.println("[A1-DELETED-NOTICE] row 1002 joined notice_code = " + noticeCode);
        assertNull(noticeCode);
        // 按通知单号搜不到该行
        assertEquals(0, productSalesMapper.selectPage(req(null, null, "XSFH20261130000002", null, 20)).getTotal());
        assertEquals(0, productSalesMapper.selectPage(req("XSFH20261130000002", null, null, null, 20)).getTotal());
        // 但按出库单自身单号仍能搜到
        assertEquals(List.of(1002L), ids(productSalesMapper.selectPage(req("PS2026113000002", null, null, null, 20))));
    }

    @Test
    @DisplayName("(d2) 通知单属其它租户：不匹配出 code，主行仍在")
    void testOtherTenantNotice() {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        // 所有行归租户 1；通知 9004 属租户 2，出库单 1007 引用它
        jdbcTemplate.update("UPDATE mes_wm_product_sales SET tenant_id = 1");
        jdbcTemplate.update("UPDATE mes_wm_sales_notice SET tenant_id = 1");
        insertNotice(9004L, "XSFH-TENANT2-9999", 2L);
        insertSales(1007L, "PS2026113000007", "引用其它租户通知", 9004L, "XSCK20261130000009", 2, T.plusHours(2));
        jdbcTemplate.update("UPDATE mes_wm_product_sales SET tenant_id = 1 WHERE id = 1007");

        // 对照：无租户隔离时能按该通知单号搜到 1007（说明后面的 0 行确由租户隔离造成）
        assertEquals(List.of(1007L), ids(productSalesMapper.selectPage(req("XSFH-TENANT2-9999", null, null, null, 20))));

        // 挂上与生产同类的租户拦截器（TenantLineInnerInterceptor），固定租户 1
        TenantLineInnerInterceptor tenant = new TenantLineInnerInterceptor(new TenantLineHandler() {
            @Override
            public Expression getTenantId() {
                return new LongValue(1L);
            }

            @Override
            public boolean ignoreTable(String tableName) {
                return false;
            }
        });
        List<InnerInterceptor> origin = new ArrayList<>(mybatisPlusInterceptor.getInterceptors());
        MyBatisUtils.addInterceptor(mybatisPlusInterceptor, tenant, 0);
        try {
            // 主行仍在（LEFT JOIN + 副表租户条件在 ON 上，不丢行）
            PageResult<MesWmProductSalesDO> all = productSalesMapper.selectPage(req(null, null, null, null, 20));
            assertEquals(7, all.getTotal());
            assertTrue(ids(all.getList()).contains(1007L));
            // 不匹配出 code
            assertEquals(0, productSalesMapper.selectPage(req("XSFH-TENANT2-9999", null, null, null, 20)).getTotal());
            assertEquals(0, productSalesMapper.selectPage(req(null, null, "XSFH-TENANT2-9999", null, 20)).getTotal());
            // 本租户的通知单号照常命中
            assertEquals(List.of(1004L, 1006L, 1001L),
                    ids(productSalesMapper.selectPage(req("XSFH20261130000001", null, null, null, 20))));
        } finally {
            mybatisPlusInterceptor.setInterceptors(origin);
        }
    }

    // ==================== 排序稳定性 ====================

    @Test
    @DisplayName("排序：createTime 倒序，相同按 id 倒序；连续分页不重不漏")
    void testSortStableAndPaging() {
        assertEquals(ALL_ORDERED, ids(productSalesMapper.selectPage(req(null, null, null, null, 20)).getList()));
        List<Long> paged = new ArrayList<>();
        for (int pageNo = 1; pageNo <= 3; pageNo++) {
            MesWmProductSalesPageReqVO pageReq = req(null, null, null, null, 2);
            pageReq.setPageNo(pageNo);
            paged.addAll(ids(productSalesMapper.selectPage(pageReq).getList()));
        }
        assertEquals(ALL_ORDERED, paged);
        assertEquals(6, new HashSet<>(paged).size());
    }

    // ==================== 辅助 ====================

    private MesWmProductSalesPageReqVO req(String keyword, String erpOutNo, String noticeCode, Integer status, Integer pageSize) {
        MesWmProductSalesPageReqVO reqVO = new MesWmProductSalesPageReqVO();
        reqVO.setKeyword(keyword);
        reqVO.setErpOutNo(erpOutNo);
        reqVO.setNoticeCode(noticeCode);
        reqVO.setStatus(status);
        if (pageSize != null) {
            reqVO.setPageSize(pageSize);
        }
        return reqVO;
    }

    private List<Long> ids(PageResult<MesWmProductSalesDO> result) {
        return ids(result.getList());
    }

    private List<Long> ids(List<MesWmProductSalesDO> list) {
        return list.stream().map(MesWmProductSalesDO::getId).toList();
    }

    private Object getIgnoreCase(Map<?, ?> map, String key) {
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (key.equalsIgnoreCase(String.valueOf(e.getKey()))) {
                return e.getValue();
            }
        }
        return null;
    }

    private void insertNotice(Long id, String code, Long tenantId) {
        MesWmSalesNoticeDO notice = new MesWmSalesNoticeDO();
        notice.setId(id).setCode(code).setName("通知" + code).setStatus(2);
        notice.setDeleted(false);
        salesNoticeMapper.insert(notice);
        if (tenantId != 0L) {
            new JdbcTemplate(dataSource).update("UPDATE mes_wm_sales_notice SET tenant_id = ? WHERE id = ?", tenantId, id);
        }
    }

    private void insertSales(Long id, String code, String name, Long noticeId, String erpOutNo, Integer status,
                             LocalDateTime createTime) {
        MesWmProductSalesDO sales = new MesWmProductSalesDO();
        sales.setId(id).setCode(code).setName(name).setNoticeId(noticeId).setErpOutNo(erpOutNo)
                .setClientId(id % 10).setStatus(status)
                .setSalesOrderCode("SO20261130000" + (id % 10)).setSalesDate(T.plusDays(id % 10))
                .setCreateTime(createTime);
        sales.setDeleted(false);
        productSalesMapper.insert(sales);
    }

}
