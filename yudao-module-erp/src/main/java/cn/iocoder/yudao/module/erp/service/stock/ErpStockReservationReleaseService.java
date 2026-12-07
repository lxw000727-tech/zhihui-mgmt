package cn.iocoder.yudao.module.erp.service.stock;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutItemDO;
import cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockReservationReleaseDO;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutItemMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.sale.ErpSaleOutMapper;
import cn.iocoder.yudao.module.erp.dal.mysql.stock.ErpStockReservationReleaseMapper;
import cn.iocoder.yudao.module.erp.framework.stock.ErpStockReservationProperties;
import cn.iocoder.yudao.module.system.api.notify.NotifyMessageSendApi;
import cn.iocoder.yudao.module.system.api.notify.dto.NotifySendSingleToUserReqDTO;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 库存预占超时释放（阶段二第 5 部分，ISSUE-111）。
 *
 * <p>规则：销售出库单创建即预占库存，若超过阈值（默认 168 小时 = 7 天）仍未审核，
 * 自动释放其明细占用的预占，避免长期占用可用库存影响 MRP 与接单。
 *
 * <p><b>并发安全</b>：释放与「审核通过」通过 {@code erp_sale_out.reserved_released} 的条件更新竞争
 * （0 有效 → 1 超时释放 / 2 随审核释放），只有把状态从 0 改走的一方真正动预占，另一方让行。
 * 因此释放与确认出库同时发生也不会双释放（不超卖）。
 *
 * <p><b>不改红线</b>：预占本身仍走既有 {@link ErpStockService#updateStockCountReserved}，
 * 本类只在**外层编排**调用它（函数体零改动）。
 *
 * @author 智慧管理平台
 */
@Slf4j
@Service
public class ErpStockReservationReleaseService {

    /** 预占状态：0 有效 / 1 超时释放 / 2 随审核释放 */
    public static final int RESERVED_ACTIVE = 0;
    public static final int RESERVED_RELEASED_TIMEOUT = 1;
    public static final int RESERVED_RELEASED_APPROVED = 2;

    /** 审计 logger：预占释放必须可追溯（谁、哪张单、多少量） */
    public static final String AUDIT_LOGGER = "ERP_STOCK_RESERVATION_AUDIT";
    private static final Logger AUDIT = LoggerFactory.getLogger(AUDIT_LOGGER);

    @Resource
    private ErpSaleOutMapper saleOutMapper;
    @Resource
    private ErpSaleOutItemMapper saleOutItemMapper;
    @Resource
    private ErpStockService stockService;
    @Resource
    private ErpStockReservationReleaseMapper releaseMapper;
    @Resource
    private ErpStockReservationProperties properties;
    @Resource
    private NotifyMessageSendApi notifyMessageSendApi;
    @Resource
    private TransactionTemplate transactionTemplate;
    @Resource
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void clamp() {
        properties.validateAndClamp();
        log.info("[ErpStockReservation] 预占超时阈值={}h 扫描间隔={}ms 批量={}",
                properties.getReservationTimeoutHours(), properties.getScanIntervalMs(),
                properties.getBatchSize());
    }

    @Scheduled(fixedDelayString = "${yudao.erp.stock.scan-interval-ms:600000}")
    public void scheduledScan() {
        try {
            int released = releaseTimeoutReservations();
            if (released > 0) {
                log.info("[scheduledScan][本轮释放 {} 张出库单的超时预占]", released);
            }
        } catch (Exception ex) {
            // 定时任务不能因单轮异常而停摆
            log.error("[scheduledScan][预占释放扫描异常]", ex);
        }
    }

    /**
     * 扫描并释放超时预占（跨租户）。
     *
     * @return 成功释放的出库单数量
     */
    public int releaseTimeoutReservations() {
        LocalDateTime deadline = LocalDateTime.now().minusHours(properties.getReservationTimeoutHours());
        // 用原生 SQL 取候选：ErpSaleOutDO 不带 tenant_id 字段，跨租户扫描必须显式取出租户
        List<Map<String, Object>> candidates = jdbcTemplate.queryForList(
                "SELECT id, tenant_id FROM erp_sale_out WHERE status = 10 AND reserved_released = 0 "
                        + "AND create_time < ? AND deleted = 0 ORDER BY id LIMIT "
                        + Math.max(1, properties.getBatchSize()),
                deadline);
        int count = 0;
        for (Map<String, Object> candidate : candidates) {
            Long saleOutId = ((Number) candidate.get("id")).longValue();
            Long tenantId = ((Number) candidate.get("tenant_id")).longValue();
            try {
                Boolean ok = TenantUtils.execute(tenantId, () -> releaseOne(saleOutId));
                if (Boolean.TRUE.equals(ok)) {
                    count++;
                }
            } catch (Exception ex) {
                // 单张失败不影响其它单（例如库存在此期间被人工调整导致条件更新失败）
                log.error("[releaseTimeoutReservations][出库单 {} 释放失败]", saleOutId, ex);
            }
        }
        return count;
    }

    /**
     * 释放单张出库单的预占。
     *
     * @return true = 本次抢到并完成释放
     */
    public boolean releaseOne(Long saleOutId) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        // 1) 条件推进：0 → 1，与审核抢同一行
        if (saleOutMapper.casReservationReleased(saleOutId, tenantId,
                RESERVED_ACTIVE, RESERVED_RELEASED_TIMEOUT) != 1) {
            log.debug("[releaseOne][出库单 {} 已被审核或已释放，让行]", saleOutId);
            return false;
        }
        Boolean done = transactionTemplate.execute(status -> {
            ErpSaleOutDO out = saleOutMapper.selectById(saleOutId);
            List<ErpSaleOutItemDO> items = saleOutItemMapper.selectListByOutId(saleOutId);
            LocalDateTime now = LocalDateTime.now();
            for (ErpSaleOutItemDO item : items) {
                // 外层编排调用既有预占更新（函数体零改动）
                stockService.updateStockCountReserved(item.getProductId(), item.getWarehouseId(),
                        item.getCount().negate());
                ErpStockReservationReleaseDO release = new ErpStockReservationReleaseDO();
                release.setSaleOutId(saleOutId);
                release.setSaleOutNo(out == null ? null : out.getNo());
                release.setOrderId(out == null ? null : out.getOrderId());
                release.setProductId(item.getProductId());
                release.setWarehouseId(item.getWarehouseId());
                release.setReleaseCount(item.getCount());
                release.setReason(ErpStockReservationReleaseDO.REASON_TIMEOUT);
                releaseMapper.insert(release);
            }
            return true;
        });
        if (!Boolean.TRUE.equals(done)) {
            return false;
        }
        ErpSaleOutDO out = saleOutMapper.selectById(saleOutId);
        AUDIT.warn("event=RESERVATION_RELEASED decision=TIMEOUT sale_out_id={} sale_out_no={} order_id={} "
                        + "timeout_hours={} tenant_id={}",
                saleOutId, out == null ? "" : out.getNo(), out == null ? "" : out.getOrderId(),
                properties.getReservationTimeoutHours(), tenantId);
        notifyOrderCreator(out);
        log.info("[releaseOne][出库单 {} 超时预占已释放]", saleOutId);
        return true;
    }

    /**
     * 通知订单创建人（复用系统站内信；失败只记日志，不回滚已完成的释放）
     */
    private void notifyOrderCreator(ErpSaleOutDO out) {
        if (out == null || out.getOrderId() == null) {
            return;
        }
        try {
            var order = saleOrderCreatorOf(out.getOrderId());
            if (order == null || order.creatorId() == null) {
                return;
            }
            NotifySendSingleToUserReqDTO reqDTO = new NotifySendSingleToUserReqDTO();
            reqDTO.setUserId(order.creatorId());
            reqDTO.setTemplateCode("stock_reservation_released");
            reqDTO.setTemplateParams(Map.of(
                    "outNo", out.getNo() == null ? String.valueOf(out.getId()) : out.getNo(),
                    "hours", String.valueOf(properties.getReservationTimeoutHours()),
                    "orderNo", order.orderNo() == null ? "" : order.orderNo()));
            notifyMessageSendApi.sendSingleMessageToAdmin(reqDTO);
        } catch (Exception ex) {
            log.warn("[notifyOrderCreator][出库单 {} 通知失败：{}]", out.getId(), ex.toString());
        }
    }

    /** 订单创建人最小视图（直接查订单表，避免引入订单服务的额外校验与事务语义） */
    private OrderCreator saleOrderCreatorOf(Long orderId) {
        List<OrderCreator> rows = jdbcTemplate.query(
                "SELECT creator, no FROM erp_sale_order WHERE id = ? AND tenant_id = ? AND deleted = 0",
                (rs, i) -> {
                    String creator = rs.getString("creator");
                    Long creatorId = null;
                    try {
                        creatorId = creator == null ? null : Long.parseLong(creator.trim());
                    } catch (NumberFormatException ignored) {
                        // creator 非用户 id（如 system:no-login-context）
                    }
                    return new OrderCreator(creatorId, rs.getString("no"));
                }, orderId, TenantContextHolder.getRequiredTenantId());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private record OrderCreator(Long creatorId, String orderNo) {
    }

}