package cn.iocoder.yudao.module.mes.service.wm.materialstock;

import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.mes.dal.dataobject.wm.materialstock.MesWmMaterialStockAlertBO;
import cn.iocoder.yudao.module.mes.dal.mysql.wm.materialstock.MesWmMaterialStockMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * 阶段二：库存安全库存预警聚合（低于/等于/高于 + 缺口与排序）
 */
class MesWmMaterialStockAlertTest extends BaseMockitoUnitTest {

    @InjectMocks
    private MesWmMaterialStockServiceImpl materialStockService;

    @Mock
    private MesWmMaterialStockMapper materialStockMapper;

    @Test
    @DisplayName("仅现存量严格低于安全库存的物料入选，缺口=安全-现存，按缺口倒序")
    void testAlertList() {
        when(materialStockMapper.selectSafetyStockAlertList()).thenReturn(List.of(
                bo(1L, "M-A", "物料A", "50", "100"),   // 低于：缺口 50
                bo(2L, "M-B", "物料B", "100", "100"),  // 等于：不预警
                bo(3L, "M-C", "物料C", "150", "100"),  // 高于：不预警
                bo(4L, "M-D", "物料D", "0", "100")     // 低于：缺口 100
        ));

        List<MesWmMaterialStockAlertBO> result = materialStockService.getSafetyStockAlertList();

        assertEquals(2, result.size());
        assertEquals(4L, result.get(0).getItemId());
        assertEquals(0, result.get(0).getShortage().compareTo(new BigDecimal("100")));
        assertEquals(1L, result.get(1).getItemId());
        assertEquals(0, result.get(1).getShortage().compareTo(new BigDecimal("50")));
    }

    @Test
    @DisplayName("安全库存为空/null 现存量不入选（防御异常数据）")
    void testAlertListSkipsNull() {
        MesWmMaterialStockAlertBO nullSafety = bo(5L, "M-E", "物料E", "10", null);
        MesWmMaterialStockAlertBO nullStock = bo(6L, "M-F", "物料F", null, "100");
        when(materialStockMapper.selectSafetyStockAlertList()).thenReturn(List.of(nullSafety, nullStock));

        assertEquals(0, materialStockService.getSafetyStockAlertList().size());
    }

    private MesWmMaterialStockAlertBO bo(Long id, String code, String name, String stock, String safety) {
        MesWmMaterialStockAlertBO bo = new MesWmMaterialStockAlertBO();
        bo.setItemId(id);
        bo.setItemCode(code);
        bo.setItemName(name);
        bo.setStockQuantity(stock == null ? null : new BigDecimal(stock));
        bo.setSafetyStock(safety == null ? null : new BigDecimal(safety));
        return bo;
    }

}