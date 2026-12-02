package cn.iocoder.yudao.module.erp.service.stock;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReconDiffDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockReconDiffMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockRecordMapper;
import cn.iocoder.yudao.module.system.dal.dataobject.tenant.TenantDO;
import cn.iocoder.yudao.module.system.service.tenant.TenantService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** 库存对账巡检：零差异、差异记录、单租户失败不中断 */
class ErpStockReconServiceTest extends BaseMockitoUnitTest {

    @InjectMocks
    private ErpStockReconServiceImpl service;

    @Mock
    private ErpStockMapper stockMapper;
    @Mock
    private ErpStockRecordMapper stockRecordMapper;
    @Mock
    private ErpSaleOutMapper saleOutMapper;
    @Mock
    private ErpSaleOutItemMapper saleOutItemMapper;
    @Mock
    private ErpStockReconDiffMapper reconDiffMapper;
    @Mock
    private TenantService tenantService;

    @Test
    @DisplayName("正常数据：数量与预占均一致 → 零差异")
    void testRun_noDiff() {
        givenTenants(1L);
        ErpStockDO stock = new ErpStockDO().setProductId(10L).setWarehouseId(20L)
                .setCount(new BigDecimal("8")).setReservedCount(BigDecimal.ZERO);
        when(stockMapper.selectList()).thenReturn(List.of(stock));
        when(stockRecordMapper.selectProductWarehouseCountSumMap()).thenReturn(Map.of("10:20", new BigDecimal("8")));
        when(saleOutMapper.selectListByStatus(anyInt())).thenReturn(List.of());

        ErpStockReconService.ReconSummary summary = service.run("BATCH-ZERO");

        assertEquals(0, summary.diffCount());
        assertEquals(1, summary.tenantCount());
        verify(reconDiffMapper, never()).insert(any(ErpStockReconDiffDO.class));
    }

    @Test
    @DisplayName("差异数据：数量差 2、预占差 1 → 落两条差异记录")
    void testRun_withDiff() {
        givenTenants(1L);
        ErpStockDO stock = new ErpStockDO().setProductId(10L).setWarehouseId(20L)
                .setCount(new BigDecimal("10")).setReservedCount(new BigDecimal("2"));
        when(stockMapper.selectList()).thenReturn(List.of(stock));
        when(stockRecordMapper.selectProductWarehouseCountSumMap()).thenReturn(Map.of("10:20", new BigDecimal("8")));
        when(saleOutMapper.selectListByStatus(anyInt())).thenReturn(List.of());

        ErpStockReconService.ReconSummary summary = service.run("BATCH-DIFF");

        assertEquals(2, summary.diffCount());
        ArgumentCaptor<ErpStockReconDiffDO> captor = ArgumentCaptor.forClass(ErpStockReconDiffDO.class);
        verify(reconDiffMapper, times(2)).insert(captor.capture());
        assertTrue(captor.getAllValues().stream().anyMatch(d -> "STOCK_COUNT".equals(d.getCheckType())
                && d.getDiffValue().compareTo(new BigDecimal("2")) == 0));
        assertTrue(captor.getAllValues().stream().anyMatch(d -> "RESERVED_COUNT".equals(d.getCheckType())
                && d.getDiffValue().compareTo(new BigDecimal("2")) == 0));
    }

    @Test
    @DisplayName("单租户失败不中断其他租户")
    void testRun_oneTenantFails_continueOthers() {
        givenTenants(1L, 2L);
        when(stockMapper.selectList())
                .thenThrow(new RuntimeException("mock fail tenant 1"))
                .thenReturn(List.of());

        ErpStockReconService.ReconSummary summary = service.run("BATCH-FAIL");

        assertEquals(2, summary.tenantCount());
        assertEquals(List.of(1L), summary.failedTenantIds());
    }

    private void givenTenants(Long... ids) {
        List<TenantDO> tenants = java.util.Arrays.stream(ids).map(id -> {
            TenantDO tenant = new TenantDO();
            tenant.setId(id);
            return tenant;
        }).toList();
        when(tenantService.getTenantListByStatus(anyInt())).thenReturn(tenants);
    }
}