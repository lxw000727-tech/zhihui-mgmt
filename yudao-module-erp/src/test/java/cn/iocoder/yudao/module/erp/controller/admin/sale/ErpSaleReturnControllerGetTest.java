package cn.iocoder.yudao.module.erp.controller.admin.sale;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.returns.ErpSaleReturnRespVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleReturnMapper;
import cn.iocoder.yudao.module.erp.dal.redis.no.ErpNoRedisDAO;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.erp.service.finance.ErpAccountService;
import cn.iocoder.yudao.module.erp.service.product.ErpProductService;
import cn.iocoder.yudao.module.erp.service.sale.ErpCustomerService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleRefundService;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleReturnServiceImpl;
import cn.iocoder.yudao.module.erp.service.sale.ErpSaleOrderService;
import cn.iocoder.yudao.module.erp.service.sale.bo.ErpSaleRefundCapSummaryBO;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockRecordService;
import cn.iocoder.yudao.module.erp.service.stock.ErpStockService;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * L116：销售退货详情 VO 补留痕四字段（refundConfirmUserId / refundConfirmTime / refundConfirmRemark / closedTime）
 *
 * 接口层断言：直接调用 {@link ErpSaleReturnController#getSaleReturn(Long)}，入库一行「已人工确认并关闭」的退货单
 * （取值口径与租户 1 的 15027 一致），断言接口返回的四字段与库中读回的值逐项相等。
 * 对真实 15027 的线上接口比对在重打包重启后进行（见 final-report）。
 */
@Import({ErpSaleReturnServiceImpl.class, ErpSaleReturnController.class})
class ErpSaleReturnControllerGetTest extends BaseDbUnitTest {

    private static final LocalDateTime CONFIRM_TIME = LocalDateTime.of(2026, 12, 1, 12, 25, 0);

    @Resource
    private ErpSaleReturnController saleReturnController;
    @Resource
    private ErpSaleReturnMapper saleReturnMapper;

    @MockitoBean
    private ErpSaleRefundService saleRefundService;
    @MockitoBean
    private ErpStockService stockService;
    @MockitoBean
    private ErpProductService productService;
    @MockitoBean
    private ErpCustomerService customerService;
    @MockitoBean
    private ErpNoRedisDAO noRedisDAO;
    @MockitoBean
    private ErpSaleOrderService saleOrderService;
    @MockitoBean
    private ErpAccountService accountService;
    @MockitoBean
    private ErpStockRecordService stockRecordService;
    @MockitoBean
    private AdminUserApi adminUserApi;

    @Test
    @DisplayName("详情接口：四留痕字段与库值逐项一致（人工确认人 9500、时间、备注、关闭时间）")
    void testGet_fourTraceFields_matchDbValues() {
        when(productService.getProductVOMap(any())).thenReturn(Collections.emptyMap());
        long returnId = givenConfirmedAndClosedReturn();

        CommonResult<ErpSaleReturnRespVO> result = saleReturnController.getSaleReturn(returnId);

        // 以库中读回的 DO 为基准
        ErpSaleReturnDO db = saleReturnMapper.selectById(returnId);
        ErpSaleReturnRespVO vo = result.getData();
        assertNotNull(vo);
        assertEquals(db.getRefundConfirmUserId(), vo.getRefundConfirmUserId());
        assertEquals(db.getRefundConfirmTime(), vo.getRefundConfirmTime());
        assertEquals(db.getRefundConfirmRemark(), vo.getRefundConfirmRemark());
        assertEquals(db.getClosedTime(), vo.getClosedTime());
        // 同时钉死具体取值，防止「两边同为 null」造成的假绿
        assertEquals(9500L, vo.getRefundConfirmUserId());
        assertEquals(LocalDateTime.of(2026, 12, 1, 12, 25, 0), vo.getRefundConfirmTime());
        assertEquals("D-L75 人工确认退款完成", vo.getRefundConfirmRemark());
        assertEquals(LocalDateTime.of(2026, 12, 1, 12, 25, 0), vo.getClosedTime());
    }

    @Test
    @DisplayName("详情接口：自动置位（未经人工确认）时四字段保持为空，不串值")
    void testGet_autoConfirmed_traceFieldsStayNull() {
        when(productService.getProductVOMap(any())).thenReturn(Collections.emptyMap());
        long returnId = givenConfirmedAndClosedReturn();
        // 抹掉人工确认留痕：仅保留关闭时间（updateById 会忽略 null 字段，须用 UpdateWrapper 显式置空）
        saleReturnMapper.update(new LambdaUpdateWrapper<ErpSaleReturnDO>()
                .eq(ErpSaleReturnDO::getId, returnId)
                .set(ErpSaleReturnDO::getRefundConfirmUserId, null)
                .set(ErpSaleReturnDO::getRefundConfirmTime, null)
                .set(ErpSaleReturnDO::getRefundConfirmRemark, null));
        assertNull(saleReturnMapper.selectById(returnId).getRefundConfirmUserId()); // 前置条件成立

        ErpSaleReturnRespVO vo = saleReturnController.getSaleReturn(returnId).getData();

        assertNull(vo.getRefundConfirmUserId());
        assertNull(vo.getRefundConfirmTime());
        assertNull(vo.getRefundConfirmRemark());
        assertEquals(LocalDateTime.of(2026, 12, 1, 12, 25, 0), vo.getClosedTime());
    }

    @Test
    @DisplayName("分页接口（L119）：cap 三字段取自额度汇总；汇总缺失的单据三字段留空而非 0")
    void testPage_capFieldsPopulatedOrLeftNull() {
        when(productService.getProductVOMap(any())).thenReturn(Collections.emptyMap());
        long withCap = givenReturn("XSTH-CAP-1", "100", "620");
        long withoutCap = givenReturn("XSTH-CAP-2", "100", "50");
        when(saleRefundService.getSaleRefundCapSummaryMap(any(), any())).thenReturn(Map.of(withCap,
                new ErpSaleRefundCapSummaryBO().setRefundedPrice(new BigDecimal("620"))
                        .setCapAmount(new BigDecimal("620")).setRemainingAmount(BigDecimal.ZERO)));

        PageResult<ErpSaleReturnRespVO> page = saleReturnController.getSaleReturnPage(new ErpSaleReturnPageReqVO()).getData();

        assertEquals(2, page.getList().size());
        ErpSaleReturnRespVO capped = page.getList().stream().filter(vo -> vo.getId().equals(withCap)).findFirst().orElseThrow();
        assertEquals(new BigDecimal("620"), capped.getCapAmount());
        assertEquals(new BigDecimal("620"), capped.getRefundedPrice());
        assertEquals(BigDecimal.ZERO, capped.getRemainingAmount());
        ErpSaleReturnRespVO uncapped = page.getList().stream().filter(vo -> vo.getId().equals(withoutCap)).findFirst().orElseThrow();
        assertNull(uncapped.getCapAmount(), "计算失败不得以 0 冒充");
        assertNull(uncapped.getRefundedPrice());
        assertNull(uncapped.getRemainingAmount());
    }

    private long givenConfirmedAndClosedReturn() {
        ErpSaleReturnDO saleReturn = new ErpSaleReturnDO()
                .setNo("XSTH20261201000001").setStatus(ErpAuditStatus.APPROVE.getStatus())
                .setCustomerId(1L).setReturnTime(LocalDateTime.of(2026, 12, 1, 12, 0))
                .setTotalCount(BigDecimal.ONE).setTotalPrice(new BigDecimal("500"))
                .setRefundPrice(new BigDecimal("300"))
                .setGoodsFinished(true).setRefundFinished(true).setClosed(true)
                .setClosedTime(CONFIRM_TIME)
                .setRefundConfirmUserId(9500L).setRefundConfirmTime(CONFIRM_TIME)
                .setRefundConfirmRemark("D-L75 人工确认退款完成");
        saleReturnMapper.insert(saleReturn);
        return saleReturn.getId();
    }

    /** 列表用最小夹具：带 creator（分页组装会按 creator 取管理员名称） */
    private long givenReturn(String no, String totalPrice, String refundPrice) {
        ErpSaleReturnDO saleReturn = new ErpSaleReturnDO()
                .setNo(no).setStatus(ErpAuditStatus.APPROVE.getStatus())
                .setCustomerId(1L).setReturnTime(LocalDateTime.of(2026, 12, 1, 12, 0))
                .setTotalCount(BigDecimal.ONE).setTotalPrice(new BigDecimal(totalPrice))
                .setRefundPrice(new BigDecimal(refundPrice));
        saleReturn.setCreator("9500");
        saleReturnMapper.insert(saleReturn);
        return saleReturn.getId();
    }

}
