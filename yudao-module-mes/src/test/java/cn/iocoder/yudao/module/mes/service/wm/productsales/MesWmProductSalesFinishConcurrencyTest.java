package cn.iocoder.yudao.module.mes.service.wm.productsales;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesDetailDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.productsales.MesWmProductSalesLineDO;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.productsales.MesWmProductSalesMapper;
import cn.iocoder.yudao.module.mes.enums.wm.MesWmProductSalesStatusEnum;
import cn.iocoder.yudao.module.mes.service.md.client.MesMdClientService;
import cn.iocoder.yudao.module.mes.service.md.autocode.MesMdAutoCodeRecordService;
import cn.iocoder.yudao.module.mes.service.wm.salesnotice.MesWmSalesNoticeLineService;
import cn.iocoder.yudao.module.mes.service.wm.salesnotice.MesWmSalesNoticeService;
import cn.iocoder.yudao.module.mes.service.wm.transaction.MesWmTransactionService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.WM_PRODUCT_SALES_CANNOT_FINISH;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * L166/L167：销售出库完成并发加固（真实 H2 + 独立事务 + CAS）
 */
@Import(MesWmProductSalesServiceImpl.class)
@EnableTransactionManagement
class MesWmProductSalesFinishConcurrencyTest extends BaseDbUnitTest {

    private static final int WAIT_SECONDS = 10;

    @Resource
    private MesWmProductSalesService productSalesService;
    @Resource
    private MesWmProductSalesMapper productSalesMapper;

    @MockitoBean
    private MesWmProductSalesLineService productSalesLineService;
    @MockitoBean
    private MesWmProductSalesDetailService productSalesDetailService;
    @MockitoBean
    private MesMdClientService clientService;
    @MockitoBean
    private MesWmSalesNoticeService salesNoticeService;
    @MockitoBean
    private MesWmSalesNoticeLineService salesNoticeLineService;
    @MockitoBean
    private MesMdAutoCodeRecordService autoCodeRecordService;
    @MockitoBean
    private MesWmTransactionService wmTransactionService;

    @Test
    @DisplayName("同一出库单并发完成：只扣减一次，第二次报状态错误，事务只生成一套")
    void testFinishConcurrent_onlyOnce() throws Exception {
        MesWmProductSalesDO sales = MesWmProductSalesDO.builder()
                .code("TEST-MESFIX-PS-1").status(MesWmProductSalesStatusEnum.APPROVED.getStatus())
                .clientId(1L).build();
        productSalesMapper.insert(sales);

        MesWmProductSalesLineDO line = MesWmProductSalesLineDO.builder()
                .id(11L).salesId(sales.getId()).itemId(1L).quantity(new BigDecimal("5")).build();
        MesWmProductSalesDetailDO detail = MesWmProductSalesDetailDO.builder()
                .id(21L).salesId(sales.getId()).lineId(11L).itemId(1L)
                .quantity(new BigDecimal("5")).build();
        when(productSalesLineService.getProductSalesLineListBySalesId(sales.getId())).thenReturn(List.of(line));
        when(productSalesDetailService.getProductSalesDetailListByLineId(11L)).thenReturn(List.of(detail));
        when(productSalesDetailService.getProductSalesDetailListBySalesId(sales.getId())).thenReturn(List.of(detail));

        List<Throwable> errors = race(
                () -> productSalesService.finishProductSales(sales.getId()),
                () -> productSalesService.finishProductSales(sales.getId()));

        assertEquals(1, errors.size(), () -> "errors=" + errors);
        assertTrue(errors.get(0) instanceof ServiceException, () -> "errors=" + errors);
        assertEquals(WM_PRODUCT_SALES_CANNOT_FINISH.getCode(), ((ServiceException) errors.get(0)).getCode());
        assertEquals(MesWmProductSalesStatusEnum.FINISHED.getStatus(),
                productSalesMapper.selectById(sales.getId()).getStatus());
        verify(wmTransactionService, times(1)).createTransactionList(anyList());
    }

    private List<Throwable> race(Runnable... actions) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(actions.length);
        CyclicBarrier barrier = new CyclicBarrier(actions.length);
        List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (Runnable action : actions) {
                futures.add(pool.submit(() -> {
                    try {
                        barrier.await(WAIT_SECONDS, TimeUnit.SECONDS);
                        action.run();
                    } catch (Throwable t) {
                        errors.add(t);
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get(WAIT_SECONDS * 3L, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(WAIT_SECONDS, TimeUnit.SECONDS);
        }
        return errors;
    }
}