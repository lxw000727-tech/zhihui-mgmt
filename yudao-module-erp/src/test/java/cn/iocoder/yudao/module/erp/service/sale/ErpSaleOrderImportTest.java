package cn.iocoder.yudao.module.erp.service.sale;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.iocoder.yudao.framework.test.core.ut.BaseDbUnitTest;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportRowDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportTaskDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderImportRowMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderImportTaskMapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * 销售订单批量导入（阶段二第 4 部分）：状态机汇总、行级错误码透传、幂等键。
 *
 * <p>不测 HTTP 上传（涉及 multipart），只测处理逻辑；上传与幂等由 live 验收覆盖。
 */
@Import({ErpSaleOrderImportServiceImpl.class, ErpSaleOrderImportTest.TxConfig.class})
@EnableTransactionManagement
class ErpSaleOrderImportTest extends BaseDbUnitTest {

    private static final long OPERATOR = 9500L;
    private static final String HASH = "hash-abc";

    @Resource
    private ErpSaleOrderImportService importService;
    @Resource
    private ErpSaleOrderImportTaskMapper taskMapper;
    @Resource
    private ErpSaleOrderImportRowMapper rowMapper;

    @MockitoBean
    private ErpSaleOrderService saleOrderService;
    @MockitoBean
    private cn.iocoder.yudao.module.mq.service.outbox.MqOutboxService mqOutboxService;
    @MockitoBean
    private cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpCustomerMapper customerMapper;
    @MockitoBean
    private cn.iocoder.yudao.module.erp.dal.mysql.product.ErpProductMapper productMapper;

    @BeforeEach
    void setUp() {
        reset(saleOrderService);
        // 导入按名称解析客户/产品：用替身返回主数据（测试库不需要真实主数据表结构）
        reset(customerMapper, productMapper);
        cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO customer =
                new cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO();
        customer.setId(6056L);
        customer.setName("客户A");
        when(customerMapper.selectOne(org.mockito.ArgumentMatchers.<com.baomidou.mybatisplus.core.toolkit.support.SFunction<cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO, ?>>any(), any())).thenReturn(customer);
        cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO product =
                new cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO();
        product.setId(7217L);
        product.setName("产品A");
        product.setUnitId(12L);
        when(productMapper.selectOne(org.mockito.ArgumentMatchers.<com.baomidou.mybatisplus.core.toolkit.support.SFunction<cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO, ?>>any(), any())).thenReturn(product);
    }

    @Test
    @DisplayName("全部成功：任务状态 DONE，成功/失败行数正确")
    void allSuccess() {
        Long taskId = insertTask();
        insertRow(taskId, 2, "客户A", "产品A", "1", "8.5");
        insertRow(taskId, 3, "客户A", "产品A", "2", "8.5");
        when(saleOrderService.createSaleOrder(any())).thenReturn(9001L, 9002L);

        importService.process(taskId);

        ErpSaleOrderImportTaskDO task = taskMapper.selectById(taskId);
        assertEquals(ErpSaleOrderImportTaskDO.STATUS_DONE, task.getStatus());
        assertEquals(2, task.getSuccessRows());
        assertEquals(0, task.getFailedRows());
        List<ErpSaleOrderImportRowDO> rows = rowMapper.selectListByTaskId(taskId);
        assertEquals(9001L, rows.get(0).getOrderId());
        assertEquals(9002L, rows.get(1).getOrderId());
    }

    @Test
    @DisplayName("部分失败：状态 PARTIAL_FAILED，失败行保留原始错误码与原因")
    void partialFailure() {
        Long taskId = insertTask();
        insertRow(taskId, 2, "客户A", "产品A", "1", "8.5");
        ErpSaleOrderImportRowDO bad = insertRow(taskId, 3, "客户A", "产品A", "abc", "8.5");
        when(saleOrderService.createSaleOrder(any())).thenReturn(9001L);

        importService.process(taskId);

        ErpSaleOrderImportTaskDO task = taskMapper.selectById(taskId);
        assertEquals(ErpSaleOrderImportTaskDO.STATUS_PARTIAL_FAILED, task.getStatus());
        assertEquals(1, task.getSuccessRows());
        assertEquals(1, task.getFailedRows());

        ErpSaleOrderImportRowDO failed = rowMapper.selectById(bad.getId());
        assertEquals(ErpSaleOrderImportRowDO.STATUS_FAILED, failed.getStatus());
        // 数量非法在导入解析层就被拦下（导入自有的行校验码）
        assertEquals(1_030_609_004, failed.getErrorCode());
        assertTrue(failed.getErrorMsg().contains("数量"));
    }

    @Test
    @DisplayName("手工建单的业务异常原样透传：errorCode/errorMsg 与建单同码同文")
    void manualValidationErrorIsPropagated() {
        Long taskId = insertTask();
        ErpSaleOrderImportRowDO row = insertRow(taskId, 2, "客户A", "产品A", "1", "8.5");
        ServiceException boom = new ServiceException(1_030_200_007, "销售订单明细不能为空");
        when(saleOrderService.createSaleOrder(any())).thenThrow(boom);

        importService.process(taskId);

        ErpSaleOrderImportRowDO failed = rowMapper.selectById(row.getId());
        assertEquals(ErpSaleOrderImportRowDO.STATUS_FAILED, failed.getStatus());
        assertEquals(1_030_200_007, failed.getErrorCode(), "必须透传手工建单的错误码");
        assertEquals("销售订单明细不能为空", failed.getErrorMsg());
    }

    @Test
    @DisplayName("幂等：已终态任务重复处理不重复建单")
    void terminalTaskIsSkipped() {
        Long taskId = insertTask();
        insertRow(taskId, 2, "客户A", "产品A", "1", "8.5");
        when(saleOrderService.createSaleOrder(any())).thenReturn(9001L);

        importService.process(taskId);
        importService.process(taskId); // 第二次应直接跳过

        ErpSaleOrderImportTaskDO task = taskMapper.selectById(taskId);
        assertEquals(ErpSaleOrderImportTaskDO.STATUS_DONE, task.getStatus());
        assertEquals(1, task.getSuccessRows(), "不得重复建单");
    }

    @Test
    @DisplayName("同一操作人 + 同一文件哈希只有一个任务（唯一键）")
    void uniqueTaskPerHashAndOperator() {
        Long first = insertTask();
        ErpSaleOrderImportTaskDO duplicate = new ErpSaleOrderImportTaskDO();
        duplicate.setFileName("dup.xlsx");
        duplicate.setFileHash(HASH);
        duplicate.setOperatorId(OPERATOR);
        duplicate.setStatus(ErpSaleOrderImportTaskDO.STATUS_TODO);
        // H2 上应抛唯一键冲突
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> taskMapper.insert(duplicate));
        assertNotNull(first);
    }

    /** BaseDbUnitTest 不含 TransactionTemplate 自动配置，这里手工补一个 */
    @org.springframework.boot.test.context.TestConfiguration
    static class TxConfig {
        @org.springframework.context.annotation.Bean
        org.springframework.transaction.support.TransactionTemplate transactionTemplate(
                org.springframework.transaction.PlatformTransactionManager tm) {
            return new org.springframework.transaction.support.TransactionTemplate(tm);
        }
    }

    // ========== helpers ==========

    private Long insertTask() {
        ErpSaleOrderImportTaskDO task = new ErpSaleOrderImportTaskDO();
        task.setFileName("import.xlsx");
        task.setFileHash(HASH);
        task.setOperatorId(OPERATOR);
        task.setStatus(ErpSaleOrderImportTaskDO.STATUS_TODO);
        task.setTotalRows(0);
        task.setSuccessRows(0);
        task.setFailedRows(0);
        taskMapper.insert(task);
        return task.getId();
    }

    private ErpSaleOrderImportRowDO insertRow(Long taskId, int rowNo, String customer, String product,
                                              String quantity, String price) {
        ErpSaleOrderImportRowDO row = new ErpSaleOrderImportRowDO();
        row.setTaskId(taskId);
        row.setRowNo(rowNo);
        row.setStatus(ErpSaleOrderImportRowDO.STATUS_TODO);
        row.setCustomerName(customer);
        row.setProductName(product);
        row.setQuantity(quantity);
        row.setPrice(price);
        rowMapper.insert(row);
        return row;
    }

}