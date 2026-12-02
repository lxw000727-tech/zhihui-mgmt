package cn.iocoder.yudao.module.mes.dal.mysql.wm.materialstock;

import cn.iocoder.yudao.framework.mybatis.core.util.MyBatisUtils;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.mes.dal.dataobject.md.item.MesMdItemDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.materialstock.MesWmMaterialStockAlertBO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.materialstock.MesWmMaterialStockDO;
import cn.iocoder.yudao.module.mes.dal.mysql.md.item.MesMdItemMapper;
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
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * L145：安全库存预警 SQL 聚合层单测（真实 H2 SQL，不 mock Mapper）
 *
 * 覆盖：SUM/GROUP BY、跨仓汇总、租户条件、停用物料不预警。
 */
class MesWmMaterialStockAlertMapperTest extends BaseDbUnitTest {

    @Resource
    private MesWmMaterialStockMapper materialStockMapper;
    @Resource
    private MesMdItemMapper itemMapper;
    @Resource
    private MybatisPlusInterceptor mybatisPlusInterceptor;
    @Resource
    private DataSource dataSource;

    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Test
    @DisplayName("SQL 聚合：同一物料跨两仓 SUM 汇总（等于/低于由 Service 层再过滤）")
    void testAggregate_sumAcrossWarehouses() {
        givenItem(9001L, "M-9001", "跨仓物料", 0, true, "100", 1L);
        givenStock(9001L, 801L, "30", 1L);
        givenStock(9001L, 802L, "20", 1L);
        // 等于安全库存：SQL 聚合仍返回，Service 层按严格 < 过滤
        givenItem(9002L, "M-9002", "刚好达标", 0, true, "100", 1L);
        givenStock(9002L, 801L, "100", 1L);

        List<MesWmMaterialStockAlertBO> list = materialStockMapper.selectSafetyStockAlertList();

        assertEquals(2, list.size());
        MesWmMaterialStockAlertBO cross = list.stream()
                .filter(row -> row.getItemId().equals(9001L)).findFirst().orElseThrow();
        assertEquals(0, cross.getStockQuantity().compareTo(new BigDecimal("50")));
        assertEquals(0, cross.getSafetyStock().compareTo(new BigDecimal("100")));
        MesWmMaterialStockAlertBO equal = list.stream()
                .filter(row -> row.getItemId().equals(9002L)).findFirst().orElseThrow();
        assertEquals(0, equal.getStockQuantity().compareTo(new BigDecimal("100")));
    }

    @Test
    @DisplayName("停用物料：即使安全库存配置更低，也不进预警清单")
    void testDisabledItemExcluded() {
        givenItem(9011L, "M-9011", "启用物料", 0, true, "100", 1L);
        givenStock(9011L, 801L, "10", 1L);
        givenItem(9012L, "M-9012", "停用物料", 1, true, "100", 1L);
        givenStock(9012L, 801L, "0", 1L);

        List<MesWmMaterialStockAlertBO> list = materialStockMapper.selectSafetyStockAlertList();

        assertEquals(1, list.size());
        assertEquals(9011L, list.get(0).getItemId());
        assertTrue(list.stream().noneMatch(row -> row.getItemId().equals(9012L)));
    }

    @Test
    @DisplayName("租户条件：挂租户拦截器后只返回当前租户物料")
    void testTenantCondition() {
        givenItem(9021L, "M-9021", "租户1物料", 0, true, "100", 1L);
        givenStock(9021L, 801L, "10", 1L);
        givenItem(9022L, "M-9022", "租户2物料", 0, true, "100", 2L);
        givenStock(9022L, 801L, "0", 2L);

        // 对照：未挂租户拦截器时两行都能查到
        assertEquals(2, materialStockMapper.selectSafetyStockAlertList().size());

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
            List<MesWmMaterialStockAlertBO> list = materialStockMapper.selectSafetyStockAlertList();
            assertEquals(1, list.size());
            assertEquals(9021L, list.get(0).getItemId());
        } finally {
            mybatisPlusInterceptor.setInterceptors(origin);
        }
    }

    // ==================== 夹具 ====================

    private void givenItem(Long id, String code, String name, Integer status,
                           Boolean safeStockFlag, String minStock, Long tenantId) {
        MesMdItemDO item = MesMdItemDO.builder()
                .id(id).code(code).name(name).status(status)
                .safeStockFlag(safeStockFlag)
                .minStock(minStock == null ? null : new BigDecimal(minStock))
                .build();
        item.setDeleted(false);
        itemMapper.insert(item);
        jdbcTemplate.update("UPDATE mes_md_item SET tenant_id = ? WHERE id = ?", tenantId, id);
    }

    private void givenStock(Long itemId, Long warehouseId, String quantity, Long tenantId) {
        MesWmMaterialStockDO stock = MesWmMaterialStockDO.builder()
                .itemId(itemId).warehouseId(warehouseId)
                .quantity(new BigDecimal(quantity))
                .reservedQuantity(BigDecimal.ZERO)
                .build();
        stock.setDeleted(false);
        materialStockMapper.insert(stock);
        jdbcTemplate.update("UPDATE mes_wm_material_stock SET tenant_id = ? WHERE id = ?", tenantId, stock.getId());
    }

}