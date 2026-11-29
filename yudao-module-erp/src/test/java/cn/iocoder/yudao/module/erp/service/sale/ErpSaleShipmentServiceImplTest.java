package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.shipment.ErpSaleShipmentCreateReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentNodeDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleShipmentNodeMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import java.math.BigDecimal;
import java.util.List;

import static cn.iocoder.yudao.framework.test.core.util.AssertUtils.assertServiceException;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_EXCEED_OUT_COUNT;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_ITEMS_EMPTY;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_SHIPMENT_ITEM_COUNT_INVALID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ErpSaleShipmentServiceImplTest extends BaseMockitoUnitTest {

    private static final long OUT_ID = 10L;
    private static final long OUT_ITEM_ID = 20L;
    private static final long PRODUCT_ID = 30L;
    private static final long SHIPMENT_ID = 40L;
    private static final List<Integer> EXCLUDED_STATUSES = List.of(ErpSaleShipmentDO.STATUS_CANCELED);

    @InjectMocks
    private ErpSaleShipmentServiceImpl shipmentService;

    @Mock
    private ErpSaleOutMapper saleOutMapper;
    @Mock
    private ErpSaleOutItemMapper saleOutItemMapper;
    @Mock
    private ErpSaleShipmentMapper shipmentMapper;
    @Mock
    private ErpSaleShipmentItemMapper shipmentItemMapper;
    @Mock
    private ErpSaleShipmentNodeMapper shipmentNodeMapper;
    @Mock
    private ErpNoRedisDAO noRedisDAO;
    @Mock
    private ErpProductService productService;

    @Captor
    private ArgumentCaptor<List<ErpSaleShipmentItemDO>> shipmentItemsCaptor;

    @Test
    void testCreateSaleShipment_nullOrEmptyItems() {
        assertServiceException(() -> shipmentService.createSaleShipment(createRequest(null)), SALE_SHIPMENT_ITEMS_EMPTY);
        assertServiceException(() -> shipmentService.createSaleShipment(createRequest(List.of())), SALE_SHIPMENT_ITEMS_EMPTY);
        verifyNoWrites();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1", "0.001", "1.005"})
    void testCreateSaleShipment_invalidItemCount(String count) {
        assertServiceException(() -> shipmentService.createSaleShipment(createRequest(List.of(item(count)))),
                SALE_SHIPMENT_ITEM_COUNT_INVALID, OUT_ITEM_ID);
        verifyNoWrites();
    }

    @Test
    void testCreateSaleShipment_duplicateOutItemCombinedWithOccupiedCountExceedsOutCount() {
        stubOut();
        long previousShipmentId = 50L;
        when(shipmentMapper.selectListByOutId(OUT_ID, EXCLUDED_STATUSES))
                .thenReturn(List.of(new ErpSaleShipmentDO().setId(previousShipmentId)));
        when(shipmentItemMapper.selectListByShipmentIdIn(List.of(previousShipmentId)))
                .thenReturn(List.of(new ErpSaleShipmentItemDO().setOutItemId(OUT_ITEM_ID).setCount(new BigDecimal("3.00"))));
        // Keep the diagnostic independent of whether product names are looked up via the service or omitted.
        org.mockito.Mockito.lenient().when(productService.getProduct(PRODUCT_ID))
                .thenReturn(new ErpProductDO().setName("Test product"));

        // Each 4.00 line fits the remaining 7.00 by itself; the request total 8.00 does not.
        ServiceException exception = assertThrows(ServiceException.class, () -> shipmentService.createSaleShipment(
                createRequest(List.of(item("4.00"), item("4.00")))));
        assertEquals(SALE_SHIPMENT_EXCEED_OUT_COUNT.getCode(), exception.getCode());
        verifyNoWrites();
    }

    @Test
    void testCreateSaleShipment_duplicateOutItemExactlyFits() {
        stubOut();
        when(shipmentMapper.selectListByOutId(OUT_ID, EXCLUDED_STATUSES)).thenReturn(List.of());
        when(noRedisDAO.generate(ErpNoRedisDAO.SALE_SHIPMENT_NO_PREFIX)).thenReturn("FY-TEST");
        doAnswer(invocation -> {
            invocation.<ErpSaleShipmentDO>getArgument(0).setId(SHIPMENT_ID);
            return 1;
        }).when(shipmentMapper).insert(any(ErpSaleShipmentDO.class));

        assertEquals(SHIPMENT_ID, shipmentService.createSaleShipment(createRequest(List.of(item("4.25"), item("5.75")))));

        ArgumentCaptor<ErpSaleShipmentDO> shipmentCaptor = ArgumentCaptor.forClass(ErpSaleShipmentDO.class);
        verify(shipmentMapper).insert(shipmentCaptor.capture());
        assertEquals(0, new BigDecimal("10.00").compareTo(shipmentCaptor.getValue().getTotalCount()));
        verify(shipmentItemMapper).insertBatch(shipmentItemsCaptor.capture());
        List<ErpSaleShipmentItemDO> items = shipmentItemsCaptor.getValue();
        assertEquals(0, new BigDecimal("10.00").compareTo(items.stream()
                .map(ErpSaleShipmentItemDO::getCount).reduce(BigDecimal.ZERO, BigDecimal::add)));
        for (ErpSaleShipmentItemDO item : items) {
            assertEquals(OUT_ITEM_ID, item.getOutItemId());
            assertEquals(SHIPMENT_ID, item.getShipmentId());
            assertEquals(0, item.getSignedCount().signum());
            assertEquals(0, item.getRejectedCount().signum());
        }
        verify(shipmentNodeMapper).insert(any(ErpSaleShipmentNodeDO.class));
    }

    private void stubOut() {
        when(saleOutMapper.selectByIdForUpdate(OUT_ID)).thenReturn(new ErpSaleOutDO()
                .setId(OUT_ID).setNo("XSCK-TEST").setStatus(ErpAuditStatus.APPROVE.getStatus()));
        when(saleOutItemMapper.selectListByOutId(OUT_ID)).thenReturn(List.of(new ErpSaleOutItemDO()
                .setId(OUT_ITEM_ID).setProductId(PRODUCT_ID).setCount(new BigDecimal("10.00"))));
    }

    private void verifyNoWrites() {
        verifyNoInteractions(noRedisDAO, shipmentNodeMapper);
        verify(shipmentMapper, never()).insert(any(ErpSaleShipmentDO.class));
        verify(shipmentItemMapper, never()).insertBatch(any());
    }

    private static ErpSaleShipmentCreateReqVO createRequest(List<ErpSaleShipmentCreateReqVO.Item> items) {
        ErpSaleShipmentCreateReqVO request = new ErpSaleShipmentCreateReqVO();
        request.setOutId(OUT_ID);
        request.setDeliveryMethod(2);
        request.setCarrierName("Test carrier");
        request.setItems(items);
        return request;
    }

    private static ErpSaleShipmentCreateReqVO.Item item(String count) {
        ErpSaleShipmentCreateReqVO.Item item = new ErpSaleShipmentCreateReqVO.Item();
        item.setOutItemId(OUT_ITEM_ID);
        item.setCount(count == null ? null : new BigDecimal(count));
        return item;
    }
}
