package cn.iocoder.yudao.module.erp.service.sale;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.excel.core.util.ExcelUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderImportPageReqVO;
import cn.iocoder.yudao.module.erp.controller.admin.sale.vo.order.ErpSaleOrderSaveReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.product.ErpProductDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpCustomerDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportRowDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderImportTaskDO;
import cn.iocoder.yudao.module.erp.dal.mysql.product.ErpProductMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpCustomerMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderImportRowMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOrderImportTaskMapper;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxAppend;
import cn.iocoder.yudao.module.mq.service.outbox.MqOutboxService;
import cn.idev.excel.FastExcel;
import cn.idev.excel.ExcelWriter;
import cn.idev.excel.write.metadata.WriteSheet;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_IMPORT_CUSTOMER_NOT_FOUND;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_IMPORT_FILE_EMPTY;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_IMPORT_PRODUCT_NOT_FOUND;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_IMPORT_ROW_INVALID;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.SALE_ORDER_IMPORT_TASK_NOT_EXISTS;

/**
 * 销售订单批量导入实现。
 *
 * <p>关键设计：
 * <ul>
 *   <li><b>幂等</b>：{@code (tenant, file_hash, operator)} 唯一键；重复上传返回既有任务，不会重复建单；</li>
 *   <li><b>异步</b>：建任务后只写 outbox，真正建单在 MQ 消费端，逐行独立事务；</li>
 *   <li><b>行级校验复用手工建单</b>：直接调 {@link ErpSaleOrderService#createSaleOrder}，
 *       失败的 {@code errorCode} 原样透传——导入失败原因与手工建单**同码同文**。</li>
 * </ul>
 *
 * @author 拓普定制
 */
@Slf4j
@Service
public class ErpSaleOrderImportServiceImpl implements ErpSaleOrderImportService {

    /** 列序：0 客户名称、1 产品名称、2 数量、3 单价、4 备注 */
    private static final int COL_CUSTOMER = 0;
    private static final int COL_PRODUCT = 1;
    private static final int COL_QUANTITY = 2;
    private static final int COL_PRICE = 3;
    private static final int COL_REMARK = 4;
    private static final int MAX_ROWS = 5000;

    @Resource
    private ErpSaleOrderImportTaskMapper taskMapper;
    @Resource
    private ErpSaleOrderImportRowMapper rowMapper;
    @Resource
    private ErpCustomerMapper customerMapper;
    @Resource
    private ErpProductMapper productMapper;
    @Resource
    private ErpSaleOrderService saleOrderService;
    @Resource
    private MqOutboxService outboxService;
    @Resource
    private TransactionTemplate transactionTemplate;

    @Override
    public Long createTask(MultipartFile file, Long operatorId) throws IOException {
        if (file == null || file.isEmpty()) {
            throw exception(SALE_ORDER_IMPORT_FILE_EMPTY);
        }
        byte[] bytes = file.getBytes();
        String fileHash = DigestUtil.sha256Hex(bytes);
        // 幂等：同人同文件只建一个任务
        ErpSaleOrderImportTaskDO existing = taskMapper.selectByHashAndOperator(fileHash, operatorId);
        if (existing != null) {
            log.info("[createTask][同文件已存在任务 {}，直接返回（幂等）]", existing.getId());
            return existing.getId();
        }
        List<Map<Integer, String>> rows = readRows(file);
        if (rows.isEmpty()) {
            throw exception(SALE_ORDER_IMPORT_FILE_EMPTY);
        }
        if (rows.size() > MAX_ROWS) {
            throw exception(SALE_ORDER_IMPORT_ROW_INVALID, "单次最多 " + MAX_ROWS + " 行");
        }

        ErpSaleOrderImportTaskDO task = new ErpSaleOrderImportTaskDO();
        task.setFileName(StrUtil.blankToDefault(file.getOriginalFilename(), "import.xlsx"));
        task.setFileHash(fileHash);
        task.setOperatorId(operatorId);
        task.setStatus(ErpSaleOrderImportTaskDO.STATUS_TODO);
        task.setTotalRows(rows.size());
        task.setSuccessRows(0);
        task.setFailedRows(0);

        Long taskId;
        try {
            taskId = transactionTemplate.execute(status -> {
                taskMapper.insert(task);
                List<ErpSaleOrderImportRowDO> rowDOs = new ArrayList<>(rows.size());
                for (int i = 0; i < rows.size(); i++) {
                    Map<Integer, String> raw = rows.get(i);
                    ErpSaleOrderImportRowDO row = new ErpSaleOrderImportRowDO();
                    row.setTaskId(task.getId());
                    row.setRowNo(i + 2); // 表头占第 1 行
                    row.setStatus(ErpSaleOrderImportRowDO.STATUS_TODO);
                    row.setCustomerName(trim(raw.get(COL_CUSTOMER)));
                    row.setProductName(trim(raw.get(COL_PRODUCT)));
                    row.setQuantity(trim(raw.get(COL_QUANTITY)));
                    row.setPrice(trim(raw.get(COL_PRICE)));
                    rowDOs.add(row);
                }
                rowMapper.insertBatch(rowDOs);
                return task.getId();
            });
        } catch (DuplicateKeyException ex) {
            // 并发重复提交：唯一键兜底，返回既有任务
            ErpSaleOrderImportTaskDO raced = taskMapper.selectByHashAndOperator(fileHash, operatorId);
            if (raced == null) {
                throw ex;
            }
            return raced.getId();
        }

        // 异步：只写 outbox，由消费端逐行建单（与业务事务同源，回滚则不投递）
        outboxService.append(MqOutboxAppend.builder()
                .bizType(ErpSaleOrderImportMqConfiguration.BIZ_TYPE)
                .bizId(String.valueOf(taskId))
                .eventKey("sale-order-import:" + taskId)
                .payload(Map.of("taskId", taskId))
                .build());
        log.info("[createTask][任务 {} 已创建，共 {} 行，等待异步处理]", taskId, rows.size());
        return taskId;
    }

    @Override
    public PageResult<ErpSaleOrderImportTaskDO> getTaskPage(ErpSaleOrderImportPageReqVO reqVO, Long operatorId) {
        return taskMapper.selectPage(reqVO, operatorId);
    }

    @Override
    public ErpSaleOrderImportTaskDO getTask(Long id, Long operatorId) {
        ErpSaleOrderImportTaskDO task = taskMapper.selectById(id);
        if (task == null || !operatorId.equals(task.getOperatorId())) {
            throw exception(SALE_ORDER_IMPORT_TASK_NOT_EXISTS);
        }
        return task;
    }

    @Override
    public List<ErpSaleOrderImportRowDO> getTaskRows(Long taskId, Long operatorId) {
        getTask(taskId, operatorId); // 作用域校验
        return rowMapper.selectListByTaskId(taskId);
    }

    @Override
    public void process(Long taskId) {
        ErpSaleOrderImportTaskDO task = taskMapper.selectById(taskId);
        if (task == null) {
            log.warn("[process][任务 {} 不存在，跳过]", taskId);
            return;
        }
        if (ErpSaleOrderImportTaskDO.STATUS_DONE.equals(task.getStatus())
                || ErpSaleOrderImportTaskDO.STATUS_PARTIAL_FAILED.equals(task.getStatus())
                || ErpSaleOrderImportTaskDO.STATUS_FAILED.equals(task.getStatus())) {
            log.info("[process][任务 {} 已终态（{}），跳过（幂等）]", taskId, task.getStatus());
            return;
        }
        // 标记处理中（条件更新，防并发重复处理）
        int claimed = taskMapper.update(new ErpSaleOrderImportTaskDO()
                        .setStatus(ErpSaleOrderImportTaskDO.STATUS_PROCESSING),
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ErpSaleOrderImportTaskDO>()
                        .eq(ErpSaleOrderImportTaskDO::getId, taskId)
                        .in(ErpSaleOrderImportTaskDO::getStatus,
                                ErpSaleOrderImportTaskDO.STATUS_TODO, ErpSaleOrderImportTaskDO.STATUS_PROCESSING));
        if (claimed == 0) {
            log.info("[process][任务 {} 被其它消费者抢先处理，跳过]", taskId);
            return;
        }

        List<ErpSaleOrderImportRowDO> todoRows = rowMapper.selectTodoByTaskId(taskId);
        for (ErpSaleOrderImportRowDO row : todoRows) {
            processRow(row);
        }

        long success = rowMapper.countByTaskIdAndStatus(taskId, ErpSaleOrderImportRowDO.STATUS_DONE);
        long failed = rowMapper.countByTaskIdAndStatus(taskId, ErpSaleOrderImportRowDO.STATUS_FAILED);
        String finalStatus;
        if (failed == 0) {
            finalStatus = ErpSaleOrderImportTaskDO.STATUS_DONE;
        } else if (success == 0) {
            finalStatus = ErpSaleOrderImportTaskDO.STATUS_FAILED;
        } else {
            finalStatus = ErpSaleOrderImportTaskDO.STATUS_PARTIAL_FAILED;
        }
        taskMapper.update(new ErpSaleOrderImportTaskDO().setId(taskId).setStatus(finalStatus)
                        .setSuccessRows((int) success).setFailedRows((int) failed),
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<ErpSaleOrderImportTaskDO>()
                        .eq(ErpSaleOrderImportTaskDO::getId, taskId));
        log.info("[process][任务 {} 完成：success={} failed={} status={}]", taskId, success, failed, finalStatus);
    }

    /**
     * 单行处理：独立事务，一行失败不影响其它行。
     */
    private void processRow(ErpSaleOrderImportRowDO row) {
        try {
            transactionTemplate.executeWithoutResult(status -> doProcessRow(row));
        } catch (ServiceException ex) {
            // 业务校验失败：错误码与手工建单同源
            rowMapper.updateById(new ErpSaleOrderImportRowDO().setId(row.getId())
                    .setStatus(ErpSaleOrderImportRowDO.STATUS_FAILED)
                    .setErrorCode(ex.getCode()).setErrorMsg(cut(ex.getMessage(), 512)));
        } catch (Exception ex) {
            rowMapper.updateById(new ErpSaleOrderImportRowDO().setId(row.getId())
                    .setStatus(ErpSaleOrderImportRowDO.STATUS_FAILED)
                    .setErrorCode(0).setErrorMsg(cut("系统异常：" + ex.getClass().getSimpleName(), 512)));
            log.error("[processRow][行 {} 处理异常]", row.getRowNo(), ex);
        }
    }

    private void doProcessRow(ErpSaleOrderImportRowDO row) {
        if (StrUtil.isBlank(row.getCustomerName())) {
            throw exception(SALE_ORDER_IMPORT_ROW_INVALID, "客户名称不能为空");
        }
        if (StrUtil.isBlank(row.getProductName())) {
            throw exception(SALE_ORDER_IMPORT_ROW_INVALID, "产品名称不能为空");
        }
        ErpCustomerDO customer = customerMapper.selectOne(ErpCustomerDO::getName, row.getCustomerName().trim());
        if (customer == null) {
            throw exception(SALE_ORDER_IMPORT_CUSTOMER_NOT_FOUND, row.getCustomerName());
        }
        ErpProductDO product = productMapper.selectOne(ErpProductDO::getName, row.getProductName().trim());
        if (product == null) {
            throw exception(SALE_ORDER_IMPORT_PRODUCT_NOT_FOUND, row.getProductName());
        }
        BigDecimal quantity = parseDecimal(row.getQuantity(), "数量");
        BigDecimal price = parseDecimal(row.getPrice(), "单价");

        // 逐行复用手工建单的同一套校验与错误码
        ErpSaleOrderSaveReqVO reqVO = new ErpSaleOrderSaveReqVO();
        reqVO.setCustomerId(customer.getId());
        reqVO.setOrderTime(LocalDateTime.now());
        reqVO.setDiscountPercent(BigDecimal.ZERO);
        reqVO.setRemark("批量导入：" + StrUtil.blankToDefault(row.getCustomerName(), ""));
        ErpSaleOrderSaveReqVO.Item item = new ErpSaleOrderSaveReqVO.Item();
        item.setProductId(product.getId());
        item.setProductUnitId(product.getUnitId());
        item.setProductPrice(price);
        item.setCount(quantity);
        item.setTaxPercent(BigDecimal.ZERO);
        reqVO.setItems(List.of(item));

        Long orderId = saleOrderService.createSaleOrder(reqVO);
        rowMapper.updateById(new ErpSaleOrderImportRowDO().setId(row.getId())
                .setStatus(ErpSaleOrderImportRowDO.STATUS_DONE).setOrderId(orderId));
    }

    @Override
    public void writeResultFile(Long taskId, Long operatorId, HttpServletResponse response) throws IOException {
        ErpSaleOrderImportTaskDO task = getTask(taskId, operatorId);
        List<ErpSaleOrderImportRowDO> rows = rowMapper.selectListByTaskId(taskId);

        List<List<Object>> data = new ArrayList<>(rows.size());
        for (ErpSaleOrderImportRowDO row : rows) {
            data.add(List.of(
                    row.getRowNo(),
                    ErpSaleOrderImportRowDO.STATUS_DONE.equals(row.getStatus()) ? "成功" : "失败",
                    StrUtil.blankToDefault(row.getCustomerName(), ""),
                    StrUtil.blankToDefault(row.getProductName(), ""),
                    StrUtil.blankToDefault(row.getQuantity(), ""),
                    StrUtil.blankToDefault(row.getPrice(), ""),
                    row.getOrderId() == null ? "" : String.valueOf(row.getOrderId()),
                    row.getErrorCode() == null ? "" : String.valueOf(row.getErrorCode()),
                    StrUtil.blankToDefault(row.getErrorMsg(), "")));
        }
        List<List<String>> head = resultHead();

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");
        String fileName = java.net.URLEncoder.encode("订单导入结果-" + taskId + ".xlsx", java.nio.charset.StandardCharsets.UTF_8);
        response.setHeader("Content-Disposition", "attachment;filename*=utf-8''" + fileName);
        ExcelWriter writer = FastExcel.write(response.getOutputStream()).build();
        try {
            WriteSheet sheet = FastExcel.writerSheet(0, "导入结果").head(head).build();
            writer.write(data, sheet);
        } finally {
            writer.finish();
        }
    }

    private List<List<String>> resultHead() {
        return List.of(List.of("行号"), List.of("结果"), List.of("客户名称"), List.of("产品名称"),
                List.of("数量"), List.of("单价"), List.of("订单编号"), List.of("错误码"), List.of("失败原因"));
    }

    @Override
    public void writeTemplate(HttpServletResponse response) throws IOException {
        List<List<String>> head = List.of(List.of("客户名称"), List.of("产品名称"),
                List.of("数量"), List.of("单价"), List.of("备注"));
        List<List<Object>> sample = new ArrayList<>();
        sample.add(List.of("（示例）平湖拓普", "（示例）汽车内饰隔音垫", "10", "8.5", "示例行，导入前请删除"));

        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");
        String fileName = java.net.URLEncoder.encode("销售订单导入模板.xlsx", java.nio.charset.StandardCharsets.UTF_8);
        response.setHeader("Content-Disposition", "attachment;filename*=utf-8''" + fileName);
        ExcelWriter writer = FastExcel.write(response.getOutputStream()).build();
        try {
            WriteSheet sheet = FastExcel.writerSheet(0, "导入模板").head(head).build();
            writer.write(sample, sheet);
        } finally {
            writer.finish();
        }
    }

    // ========== helpers ==========

    private List<Map<Integer, String>> readRows(MultipartFile file) throws IOException {
        return ExcelUtils.read(file);
    }

    private BigDecimal parseDecimal(String raw, String field) {
        if (StrUtil.isBlank(raw)) {
            throw exception(SALE_ORDER_IMPORT_ROW_INVALID, field + "不能为空");
        }
        try {
            BigDecimal value = new BigDecimal(raw.trim());
            if (value.signum() <= 0) {
                throw exception(SALE_ORDER_IMPORT_ROW_INVALID, field + "必须大于 0");
            }
            return value;
        } catch (NumberFormatException ex) {
            throw exception(SALE_ORDER_IMPORT_ROW_INVALID, field + "不是合法数字：" + raw);
        }
    }

    private String trim(String value) {
        return value == null ? null : value.trim();
    }

    private String cut(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

}