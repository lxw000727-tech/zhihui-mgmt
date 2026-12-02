package cn.iocoder.yudao.module.mes.service.wm.itemreceipt;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.itemreceipt.MesWmItemReceiptDO;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.itemreceipt.MesWmItemReceiptDetailDO;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.itemreceipt.MesWmItemReceiptMapper;
import cn.iocoder.yudao.module.mes.enums.wm.MesWmItemReceiptStatusEnum;
import cn.iocoder.yudao.module.mes.service.md.vendor.MesMdVendorService;
import cn.iocoder.yudao.module.mes.service.qc.iqc.MesQcIqcService;
import cn.iocoder.yudao.module.mes.service.wm.arrivalnotice.MesWmArrivalNoticeService;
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

import static cn.iocoder.yudao.module.mes.enums.ErrorCodeConstants.WM_ITEM_RECEIPT_STATUS_ERROR;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * L166：采购入库完成并发加固（真实 H2 + 独立事务 + CAS）
 */
@Import(MesWmItemReceiptServiceImpl.class)
@EnableTransactionManagement
class MesWmItemReceiptFinishConcurrencyTest extends BaseDbUnitTest {

    private static final int WAIT_SECONDS = 10;

    @Resource
    private MesWmItemReceiptService itemReceiptService;
    @Resource
    private MesWmItemReceiptMapper itemReceiptMapper;

    @MockitoBean
    private MesWmItemReceiptLineService itemReceiptLineService;
    @MockitoBean
    private MesWmItemReceiptDetailService itemReceiptDetailService;
    @MockitoBean
    private MesWmArrivalNoticeService arrivalNoticeService;
    @MockitoBean
    private MesMdVendorService vendorService;
    @MockitoBean
    private MesQcIqcService iqcService;
    @MockitoBean
    private MesWmTransactionService wmTransactionService;

    @Test
    @DisplayName("同一入库单并发完成：只过账一次，第二次报状态错误，事务只生成一套")
    void testFinishConcurrent_onlyOnce() throws Exception {
        MesWmItemReceiptDO receipt = MesWmItemReceiptDO.builder()
                .code("TEST-MESFIX-IR-1").status(MesWmItemReceiptStatusEnum.APPROVED.getStatus())
                .vendorId(1L).build();
        itemReceiptMapper.insert(receipt);
        when(itemReceiptDetailService.getItemReceiptDetailListByReceiptId(receipt.getId()))
                .thenReturn(List.of(MesWmItemReceiptDetailDO.builder()
                        .receiptId(receipt.getId()).lineId(1L).itemId(1L)
                        .quantity(new BigDecimal("5")).build()));

        List<Throwable> errors = race(
                () -> itemReceiptService.finishItemReceipt(receipt.getId()),
                () -> itemReceiptService.finishItemReceipt(receipt.getId()));

        assertEquals(1, errors.size(), () -> "errors=" + errors);
        assertTrue(errors.get(0) instanceof ServiceException, () -> "errors=" + errors);
        assertEquals(WM_ITEM_RECEIPT_STATUS_ERROR.getCode(), ((ServiceException) errors.get(0)).getCode());
        assertEquals(MesWmItemReceiptStatusEnum.FINISHED.getStatus(),
                itemReceiptMapper.selectById(receipt.getId()).getStatus());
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