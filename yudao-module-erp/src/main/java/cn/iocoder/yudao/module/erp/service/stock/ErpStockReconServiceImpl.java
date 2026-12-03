package cn.iocoder.yudao.module.erp.service.stock;

import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.biz.system.logger.OperateLogCommonApi;
import cn.iocoder.yudao.framework.common.biz.system.logger.dto.OperateLogCreateReqDTO;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.erp.controller.admin.stock.vo.recon.ErpStockReconDiffPageReqVO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReconDiffDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockReconDiffMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockRecordMapper;
import cn.iocoder.yudao.module.erp.enums.ErpAuditStatus;
import cn.iocoder.yudao.module.system.dal.dataobject.tenant.TenantDO;
import cn.iocoder.yudao.module.system.service.tenant.TenantService;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.STOCK_RECON_DIFF_NOT_EXISTS;
import static cn.iocoder.yudao.module.erp.enums.ErrorCodeConstants.STOCK_RECON_DIFF_STATUS_INVALID;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * ERP 库存对账巡检实现
 *
 * 铁律：只读 erp_stock / erp_stock_record / erp_sale_out / erp_sale_out_items，
 * 只写 erp_stock_recon_diff；绝不修改任何业务库存表。
 */
@Slf4j
@Service
public class ErpStockReconServiceImpl implements ErpStockReconService {

    private static final String CHECK_STOCK_COUNT = "STOCK_COUNT";
    private static final String CHECK_RESERVED_COUNT = "RESERVED_COUNT";
    private static final DateTimeFormatter BATCH_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");

    @Resource
    private ErpStockMapper stockMapper;
    @Resource
    private ErpStockRecordMapper stockRecordMapper;
    @Resource
    private ErpSaleOutMapper saleOutMapper;
    @Resource
    private ErpSaleOutItemMapper saleOutItemMapper;
    @Resource
    private ErpStockReconDiffMapper reconDiffMapper;
    @Resource
    private TenantService tenantService;
    @Resource
    private OperateLogCommonApi operateLogApi;

    @Override
    public ReconSummary runOnce() {
        return run(LocalDateTime.now().format(BATCH_FMT));
    }

    @Override
    public ReconSummary run(String batchNo) {
        List<TenantDO> tenants = tenantService.getTenantListByStatus(CommonStatusEnum.ENABLE.getStatus());
        int tenantCount = 0;
        int checkedCount = 0;
        int diffCount = 0;
        List<Long> failedTenantIds = new ArrayList<>();
        for (TenantDO tenant : tenants) {
            tenantCount++;
            try {
                Counts counts = TenantUtils.execute(tenant.getId(), () -> reconcileTenant(batchNo, tenant.getId()));
                checkedCount += counts.checked();
                diffCount += counts.diff();
            } catch (Exception ex) {
                failedTenantIds.add(tenant.getId());
                log.error("[stock-recon][租户巡检失败] batch={} tenant={} err={}",
                        batchNo, tenant.getId(), ex.toString(), ex);
            }
        }
        ReconSummary summary = new ReconSummary(batchNo, tenantCount, checkedCount, diffCount, failedTenantIds);
        log.info("[stock-recon][完成] batch={} tenants={} checked={} diffs={} failed={}",
                batchNo, tenantCount, checkedCount, diffCount, failedTenantIds);
        return summary;
    }

    @Override
    public PageResult<ErpStockReconDiffDO> getDiffPage(ErpStockReconDiffPageReqVO reqVO) {
        return reconDiffMapper.selectPage(reqVO);
    }

    @Override
    public void dispose(Long id, Integer status, String remark) {
        if (status == null || (status != 1 && status != 2)) {
            throw exception(STOCK_RECON_DIFF_STATUS_INVALID);
        }
        ErpStockReconDiffDO diff = reconDiffMapper.selectById(id);
        if (diff == null) {
            throw exception(STOCK_RECON_DIFF_NOT_EXISTS);
        }
        Long userId = getLoginUserId();
        LocalDateTime now = LocalDateTime.now();
        if (reconDiffMapper.dispose(id, status, userId, now, remark) == 0) {
            throw exception(STOCK_RECON_DIFF_STATUS_INVALID);
        }
        try {
            OperateLogCreateReqDTO logDTO = new OperateLogCreateReqDTO();
            logDTO.setUserId(userId);
            logDTO.setUserType(UserTypeEnum.ADMIN.getValue());
            logDTO.setType("ERP_STOCK_RECON_DISPOSE");
            logDTO.setSubType(status == 1 ? "CONFIRM" : "IGNORE");
            logDTO.setBizId(id);
            logDTO.setAction("库存对账差异处置：" + (status == 1 ? "已确认" : "已忽略"));
            logDTO.setExtra("{\"remark\":\"" + (remark == null ? "" : remark.replace("\"", "")) + "\"}");
            logDTO.setRequestMethod("PUT");
            logDTO.setRequestUrl("/erp/stock-recon/disposition");
            logDTO.setUserIp("127.0.0.1");
            logDTO.setUserAgent("AI-ERP");
            operateLogApi.createOperateLogAsync(logDTO);
        } catch (Exception ex) {
            log.warn("[dispose][对账处置审计写入失败 id({})]", id, ex);
        }
    }

    /** 单租户核对（调用方已置于该租户上下文） */
    private Counts reconcileTenant(String batchNo, Long tenantId) {
        // 1. 台账
        List<ErpStockDO> stocks = stockMapper.selectList();
        Map<String, ErpStockDO> stockMap = new LinkedHashMap<>();
        for (ErpStockDO stock : stocks) {
            stockMap.put(key(stock.getProductId(), stock.getWarehouseId()), stock);
        }
        // 2. 库存流水累计（count 正数入库、负数出库，直接求和）
        Map<String, BigDecimal> recordSumMap = stockRecordMapper.selectProductWarehouseCountSumMap();
        // 3. 未完成出库占用（ERP 仅“未审核(10)”销售出库单持有预占；发运单不触碰预占）
        List<ErpSaleOutDO> pendingOuts = saleOutMapper.selectListByStatus(ErpAuditStatus.PROCESS.getStatus());
        Map<String, BigDecimal> reservedSumMap = pendingOuts.isEmpty() ? Collections.emptyMap()
                : saleOutItemMapper.selectProductWarehouseCountSumMapByOutIds(
                        pendingOuts.stream().map(ErpSaleOutDO::getId).toList());

        // 4. 并集逐 key 对比，差异只落差异表
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(stockMap.keySet());
        keys.addAll(recordSumMap.keySet());
        keys.addAll(reservedSumMap.keySet());
        int checked = 0;
        int diff = 0;
        LocalDateTime now = LocalDateTime.now();
        for (String key : keys) {
            ErpStockDO stock = stockMap.get(key);
            Long productId = stock != null ? stock.getProductId() : parseProduct(key);
            Long warehouseId = stock != null ? stock.getWarehouseId() : parseWarehouse(key);

            // 4.1 数量对账
            checked++;
            BigDecimal ledgerCount = stock != null ? nz(stock.getCount()) : BigDecimal.ZERO;
            BigDecimal recordCount = nz(recordSumMap.get(key));
            diff += insertIfDiff(batchNo, tenantId, CHECK_STOCK_COUNT, productId, warehouseId,
                    ledgerCount, recordCount, now);

            // 4.2 预占对账
            checked++;
            BigDecimal ledgerReserved = stock != null ? nz(stock.getReservedCount()) : BigDecimal.ZERO;
            BigDecimal reserved = nz(reservedSumMap.get(key));
            diff += insertIfDiff(batchNo, tenantId, CHECK_RESERVED_COUNT, productId, warehouseId,
                    ledgerReserved, reserved, now);
        }
        return new Counts(checked, diff);
    }

    private int insertIfDiff(String batchNo, Long tenantId, String checkType, Long productId, Long warehouseId,
                             BigDecimal ledgerValue, BigDecimal calculatedValue, LocalDateTime checkTime) {
        BigDecimal diff = ledgerValue.subtract(calculatedValue);
        if (diff.compareTo(BigDecimal.ZERO) == 0) {
            return 0;
        }
        reconDiffMapper.insert(ErpStockReconDiffDO.builder()
                .batchNo(batchNo).checkType(checkType).productId(productId).warehouseId(warehouseId)
                .ledgerValue(ledgerValue).calculatedValue(calculatedValue).diffValue(diff)
                .checkTime(checkTime).remark("台账值 " + ledgerValue.toPlainString()
                        + " vs 计算值 " + calculatedValue.toPlainString()).build());
        log.warn("[stock-recon][差异] batch={} tenant={} type={} product={} warehouse={} ledger={} calculated={} diff={}",
                batchNo, tenantId, checkType, productId, warehouseId, ledgerValue, calculatedValue, diff);
        return 1;
    }

    private static BigDecimal nz(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static String key(Long productId, Long warehouseId) {
        return productId + ":" + warehouseId;
    }

    private static Long parseProduct(String key) {
        return Long.valueOf(key.substring(0, key.indexOf(':')));
    }

    private static Long parseWarehouse(String key) {
        return Long.valueOf(key.substring(key.indexOf(':') + 1));
    }

    private record Counts(int checked, int diff) {
    }
}