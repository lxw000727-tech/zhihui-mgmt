package cn.iocoder.yudao.module.erp.dal.redis.no;

import cn.hutool.core.date.DatePattern;
import cn.hutool.core.date.DateUtil;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.erp.dal.redis.RedisKeyConstants;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Map;


/**
 * Erp 订单序号的 Redis DAO
 *
 * @author HUIHUI
 */
@Slf4j
@Repository
public class ErpNoRedisDAO {

    /**
     * 前缀 → 单号所在表（固定映射，仅用于取号时对齐库内最大号；不接收外部输入）
     */
    private static final Map<String, String> NO_TABLES = Map.ofEntries(
            Map.entry(ErpNoRedisDAO.STOCK_IN_NO_PREFIX, "erp_stock_in"),
            Map.entry(ErpNoRedisDAO.STOCK_OUT_NO_PREFIX, "erp_stock_out"),
            Map.entry(ErpNoRedisDAO.STOCK_MOVE_NO_PREFIX, "erp_stock_move"),
            Map.entry(ErpNoRedisDAO.STOCK_CHECK_NO_PREFIX, "erp_stock_check"),
            Map.entry(ErpNoRedisDAO.SALE_ORDER_NO_PREFIX, "erp_sale_order"),
            Map.entry(ErpNoRedisDAO.SALE_OUT_NO_PREFIX, "erp_sale_out"),
            Map.entry(ErpNoRedisDAO.SALE_RETURN_NO_PREFIX, "erp_sale_return"),
            Map.entry(ErpNoRedisDAO.SALE_REFUND_NO_PREFIX, "erp_sale_refund"),
            Map.entry(ErpNoRedisDAO.SALE_SHIPMENT_NO_PREFIX, "erp_sale_shipment"),
            Map.entry(ErpNoRedisDAO.PURCHASE_ORDER_NO_PREFIX, "erp_purchase_order"),
            Map.entry(ErpNoRedisDAO.PURCHASE_IN_NO_PREFIX, "erp_purchase_in"),
            Map.entry(ErpNoRedisDAO.PURCHASE_RETURN_NO_PREFIX, "erp_purchase_return"),
            Map.entry(ErpNoRedisDAO.FINANCE_PAYMENT_NO_PREFIX, "erp_finance_payment"),
            Map.entry(ErpNoRedisDAO.FINANCE_RECEIPT_NO_PREFIX, "erp_finance_receipt"),
            Map.entry(ErpNoRedisDAO.MRP_NO_PREFIX, "erp_mrp_run"));

    /**
     * 其它入库 {@link cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockInDO}
     */
    public static final String STOCK_IN_NO_PREFIX = "QTRK";
    /**
     * 其它出库 {@link cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockOutDO}
     */
    public static final String STOCK_OUT_NO_PREFIX = "QCKD";

    /**
     * 库存调拨 {@link cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockMoveDO}
     */
    public static final String STOCK_MOVE_NO_PREFIX = "QCDB";

    /**
     * 库存盘点 {@link cn.iocoder.yudao.module.erp.dal.dataobject.stock.ErpStockCheckDO}
     */
    public static final String STOCK_CHECK_NO_PREFIX = "QCPD";

    /**
     * 销售订单 {@link cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOrderDO}
     */
    public static final String SALE_ORDER_NO_PREFIX = "XSDD";
    /**
     * 销售出库 {@link cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleOutDO}
     */
    public static final String SALE_OUT_NO_PREFIX = "XSCK";
    /**
     * 销售退货 {@link cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleReturnDO}
     */
    public static final String SALE_RETURN_NO_PREFIX = "XSTH";
    /**
     * 售后退款单 {@link cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleRefundDO}
     */
    public static final String SALE_REFUND_NO_PREFIX = "TKD";
    /**
     * 销售发运单 {@link cn.iocoder.yudao.module.erp.dal.dataobject.sale.ErpSaleShipmentDO}（平台定制）
     */
    public static final String SALE_SHIPMENT_NO_PREFIX = "FY";

    /**
     * 采购订单 {@link cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseOrderDO}
     */
    public static final String PURCHASE_ORDER_NO_PREFIX = "CGDD";
    /**
     * 采购入库 {@link cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseInDO}
     */
    public static final String PURCHASE_IN_NO_PREFIX = "CGRK";
    /**
     * 采购退货 {@link cn.iocoder.yudao.module.erp.dal.dataobject.purchase.ErpPurchaseReturnDO}
     */
    public static final String PURCHASE_RETURN_NO_PREFIX = "CGTH";

    /**
     * 付款单 {@link cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinancePaymentDO}
     */
    public static final String FINANCE_PAYMENT_NO_PREFIX = "FKD";
    /**
     * 收款单 {@link cn.iocoder.yudao.module.erp.dal.dataobject.finance.ErpFinanceReceiptDO}
     */
    public static final String FINANCE_RECEIPT_NO_PREFIX = "SKD";

    /**
     * MRP 运算批次 {@link cn.iocoder.yudao.module.erp.dal.dataobject.mrp.ErpMrpRunDO}
     */
    public static final String MRP_NO_PREFIX = "MRP";

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 生成序号，使用当前日期，格式为 {PREFIX} + yyyyMMdd + 6 位自增
     * 例如说：QTRK 202109 000001 （没有中间空格）
     *
     * 上线硬化（L213）：Redis 重启丢键后计数会从 1 开始，与库内当日已用最大号撞车。
     * 这里先用只读 SQL 求库内当日最大号，再通过 Lua 原子地「低于 max 先抬到 max，再 INCR」，
     * 不改变单号格式、前缀与租户隔离；Redis 侧算法与 DB 查询解耦，均不写业务表。
     *
     * @param prefix 前缀
     * @return 序号
     */
    public String generate(String prefix) {
        String date = DateUtil.format(LocalDateTime.now(), DatePattern.PURE_DATE_PATTERN);
        String noPrefix = prefix + date;
        String key = RedisKeyConstants.NO + noPrefix;
        // 1. 库内当日最大号（只读；Redis 丢键/落后时作为下限）
        long dbMax = getDbMaxSequence(prefix, noPrefix);
        // 2. Lua 原子对齐并递增，避免并发下把计数改小
        Long no = stringRedisTemplate.execute(GENERATE_SCRIPT,
                java.util.Collections.singletonList(key), String.valueOf(dbMax), "86400");
        if (no == null) {
            throw new IllegalStateException("生成单号失败：Redis 脚本返回空，prefix=" + prefix);
        }
        return noPrefix + String.format("%06d", no);
    }

    /**
     * 查询库内当日已用最大序号；表名来自固定前缀映射，不接收外部输入。
     * 兼容无租户上下文的系统调用（此时按全表当日最大号对齐，只会产生空号，不会撞号）。
     */
    private long getDbMaxSequence(String prefix, String noPrefix) {
        String table = NO_TABLES.get(prefix);
        if (table == null) {
            return 0L;
        }
        Long tenantId = TenantContextHolder.getTenantId();
        String sql = "SELECT MAX(no) FROM " + table + " WHERE no LIKE ? AND deleted = 0"
                + (tenantId != null ? " AND tenant_id = ?" : "");
        String maxNo;
        try {
            maxNo = tenantId != null
                    ? jdbcTemplate.queryForObject(sql, String.class, noPrefix + "%", tenantId)
                    : jdbcTemplate.queryForObject(sql, String.class, noPrefix + "%");
        } catch (Exception ex) {
            // 查询失败不阻断取号：退回纯 Redis 计数（原行为），由调用方的唯一性校验兜底
            log.warn("[getDbMaxSequence][查询库内最大号失败，退回 Redis 计数] prefix({})", prefix, ex);
            return 0L;
        }
        if (maxNo == null || maxNo.length() <= noPrefix.length()) {
            return 0L;
        }
        try {
            return Long.parseLong(maxNo.substring(noPrefix.length()));
        } catch (NumberFormatException ex) {
            log.warn("[getDbMaxSequence][库内单号后缀非数字，忽略] no({})", maxNo);
            return 0L;
        }
    }

    @Resource
    private JdbcTemplate jdbcTemplate;

    private static final org.springframework.data.redis.core.script.DefaultRedisScript<Long> GENERATE_SCRIPT =
            new org.springframework.data.redis.core.script.DefaultRedisScript<>(
                    "local cur = tonumber(redis.call('get', KEYS[1]) or '0') " +
                    "local floor = tonumber(ARGV[1]) " +
                    "if cur < floor then redis.call('set', KEYS[1], floor) end " +
                    "local n = redis.call('incr', KEYS[1]) " +
                    "redis.call('expire', KEYS[1], ARGV[2]) " +
                    "return n", Long.class);
}
