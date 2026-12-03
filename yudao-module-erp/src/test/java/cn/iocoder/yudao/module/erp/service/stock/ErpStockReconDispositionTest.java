package cn.iocoder.yudao.module.erp.service.stock;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReconDiffDO;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockReconDiffMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.time.LocalDateTime;

import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.STOCK_RECON_DIFF_STATUS_INVALID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 阶段5：对账差异处置状态机。 */
class ErpStockReconDispositionTest extends BaseMockitoUnitTest {

    @InjectMocks
    private ErpStockReconServiceImpl service;
    @Mock
    private ErpStockReconDiffMapper reconDiffMapper;

    @BeforeEach
    void setUp() {
        ErpStockReconDiffDO diff = ErpStockReconDiffDO.builder().id(1L).status(0).build();
        lenient().when(reconDiffMapper.selectById(1L)).thenReturn(diff);
        lenient().when(reconDiffMapper.dispose(eq(1L), anyInt(), any(), any(LocalDateTime.class), any()))
                .thenReturn(1);
    }

    @Test
    @DisplayName("待处理 → 已确认：条件更新成功")
    void testDisposeConfirm() {
        service.dispose(1L, 1, "核对无误");
        verify(reconDiffMapper).dispose(eq(1L), eq(1), any(), any(LocalDateTime.class), eq("核对无误"));
    }

    @Test
    @DisplayName("非法状态/已处置：条件更新 0 行 → 拒绝")
    void testDisposeInvalid() {
        assertThrows(ServiceException.class, () -> service.dispose(1L, 3, "非法"));
        when(reconDiffMapper.dispose(eq(1L), eq(2), any(), any(LocalDateTime.class), any())).thenReturn(0);
        ServiceException ex = assertThrows(ServiceException.class, () -> service.dispose(1L, 2, "忽略"));
        assertEquals(STOCK_RECON_DIFF_STATUS_INVALID.getCode(), ex.getCode());
    }
}
