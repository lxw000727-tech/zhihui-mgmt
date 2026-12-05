package cn.iocoder.yudao.module.erp.service.stock;

import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReservationReleaseDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockReservationReleaseMapper;
import cn.iocoder.yudao.module.erp.framework.stock.ErpStockReservationProperties;
import cn.iocoder.yudao.module.system.api.notify.NotifyMessageSendApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 预占超时释放（阶段二第 5 部分，ISSUE-111）。
 *
 * <p>覆盖三件事：超时释放生效且留痕/通知；未过期不误放；**释放与审核并发只有一方成功**（不双释放）。
 */
@Import({ErpStockReservationReleaseService.class, ErpStockReservationReleaseServiceTest.TxConfig.class})
@EnableTransactionManagement
@EnableConfigurationProperties(ErpStockReservationProperties.class)
class ErpStockReservationReleaseServiceTest extends BaseDbUnitTest {

    private static final long TENANT = 1L;
    private static final long PRODUCT = 7217L;
    private static final long WAREHOUSE = 8010L;

    @Resource
    private ErpStockReservationReleaseService releaseService;
    @Resource
    private ErpSaleOutMapper saleOutMapper;
    @Resource
    private ErpSaleOutItemMapper saleOutItemMapper;
    @Resource
    private ErpStockReservationReleaseMapper releaseMapper;

    @MockitoBean
    private ErpStockService stockService;
    @MockitoBean
    private NotifyMessageSendApi notifyMessageSendApi;

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(TENANT);
        // 通知接收人来自订单创建人：先备一张订单
        jdbcTemplate.update("INSERT INTO erp_sale_order (id, no, status, creator, deleted) "
                + "VALUES (15123, 'XSDD20261205000099', 20, '9500', FALSE)");
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    @Test
    @DisplayName("超时未审核：释放预占、写审计、标记 1，并通知订单创建人")
    void timeoutReleasesAndNotifies() {
        Long outId = insertOut("OUT-TIMEOUT", LocalDateTime.now().minusHours(200), 0);
        insertItem(outId, new BigDecimal("3"));

        int released = releaseService.releaseTimeoutReservations();

        assertEquals(1, released);
        // 预占按负数回退一次
        verify(stockService, times(1)).updateStockCountReserved(eq(PRODUCT), eq(WAREHOUSE),
                org.mockito.ArgumentMatchers.argThat(v -> v.compareTo(new BigDecimal("-3")) == 0));
        assertEquals(1, saleOutMapper.selectById(outId).getReservedReleased());
        List<ErpStockReservationReleaseDO> audits = releaseMapper.selectList(null);
        assertEquals(1, audits.size());
        assertEquals(ErpStockReservationReleaseDO.REASON_TIMEOUT, audits.get(0).getReason());
        assertEquals(0, new BigDecimal("3").compareTo(audits.get(0).getReleaseCount()));
        verify(notifyMessageSendApi, times(1)).sendSingleMessageToAdmin(any());
    }

    @Test
    @DisplayName("未过期不误放")
    void notExpiredIsUntouched() {
        Long outId = insertOut("OUT-FRESH", LocalDateTime.now().minusHours(1), 0);
        insertItem(outId, new BigDecimal("2"));

        assertEquals(0, releaseService.releaseTimeoutReservations());

        verify(stockService, never()).updateStockCountReserved(anyLong(), anyLong(), any());
        assertEquals(0, saleOutMapper.selectById(outId).getReservedReleased());
    }

    @Test
    @DisplayName("并发：审核已把预占标记为 2，超时释放必须让行（不双释放）")
    void approveWinsThenReleaseSkips() {
        Long outId = insertOut("OUT-RACE", LocalDateTime.now().minusHours(200), 0);
        insertItem(outId, new BigDecimal("5"));
        // 模拟审核先抢到：0 → 2
        assertEquals(1, saleOutMapper.casReservationReleased(outId, TENANT, 0, 2));

        assertEquals(0, releaseService.releaseTimeoutReservations());

        verify(stockService, never()).updateStockCountReserved(anyLong(), anyLong(), any());
        assertEquals(2, saleOutMapper.selectById(outId).getReservedReleased(), "状态保持随审核释放");
        assertEquals(0, releaseMapper.selectList(null).size(), "不应产生超时释放审计");
    }

    @Test
    @DisplayName("已被超时释放后审核：CAS 失败，调用方应跳过预占释放（此处验证 CAS 语义）")
    void releaseWinsThenApproveSkips() {
        Long outId = insertOut("OUT-RACE2", LocalDateTime.now().minusHours(200), 0);
        insertItem(outId, new BigDecimal("4"));

        assertEquals(1, releaseService.releaseTimeoutReservations());
        assertEquals(1, saleOutMapper.selectById(outId).getReservedReleased());

        // 审核侧 CAS(0→2) 应失败 —— 由调用方据此跳过预占释放
        assertEquals(0, saleOutMapper.casReservationReleased(outId, TENANT, 0, 2));
    }

    // ========== helpers ==========

    private Long insertOut(String no, LocalDateTime createTime, int reservedReleased) {
        ErpSaleOutDO out = new ErpSaleOutDO();
        out.setNo(no);
        out.setStatus(10);
        out.setCustomerId(6056L);
        out.setOrderId(15123L);
        out.setReservedReleased(reservedReleased);
        saleOutMapper.insert(out);
        // insert 时 MP 会写 create_time=now，这里改成期望的历史时间（模拟长期未审核）
        jdbc().update("UPDATE erp_sale_out SET create_time = ? WHERE id = ?", createTime, out.getId());
        return out.getId();
    }

    private void insertItem(Long outId, BigDecimal count) {
        ErpSaleOutItemDO item = new ErpSaleOutItemDO();
        item.setOutId(outId);
        item.setProductId(PRODUCT);
        item.setWarehouseId(WAREHOUSE);
        item.setCount(count);
        item.setProductPrice(new BigDecimal("8.5"));
        item.setTotalPrice(count.multiply(new BigDecimal("8.5")));
        saleOutItemMapper.insert(item);
    }

    private org.springframework.jdbc.core.JdbcTemplate jdbc() {
        return jdbcTemplate;
    }

    @Resource
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    /** BaseDbUnitTest 不含 TransactionTemplate，手工补 */
    @org.springframework.boot.test.context.TestConfiguration
    static class TxConfig {
        @org.springframework.context.annotation.Bean
        org.springframework.transaction.support.TransactionTemplate transactionTemplate(
                org.springframework.transaction.PlatformTransactionManager tm) {
            return new org.springframework.transaction.support.TransactionTemplate(tm);
        }

        @org.springframework.context.annotation.Bean
        org.springframework.jdbc.core.JdbcTemplate jdbcTemplate(javax.sql.DataSource dataSource) {
            return new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        }
    }

}