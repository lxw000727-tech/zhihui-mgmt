package cn.iocoder.yudao.module.erp.framework.stock;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 库存预占相关配置（阶段二第 5 部分，ISSUE-111）。
 *
 * @author 智慧管理平台
 */
@ConfigurationProperties(prefix = "yudao.erp.stock")
@Data
public class ErpStockReservationProperties {

    /**
     * 预占超时阈值（小时）。超过该时长仍未审核的销售出库单，其预占会被自动释放。
     *
     * <p>默认 168 小时（7 天）：与「出库单周结」的业务节奏一致——一周内未审核的出库单
     * 基本可判定为作废/重开，继续占着可用库存会影响 MRP 与接单。
     */
    private int reservationTimeoutHours = 168;

    /**
     * 定时扫描间隔（毫秒），默认 10 分钟
     */
    private long scanIntervalMs = 600_000L;

    /** 单轮最多处理多少张出库单，避免一次扫太多把库压住 */
    private int batchSize = 100;

    public void validateAndClamp() {
        if (reservationTimeoutHours <= 0) {
            reservationTimeoutHours = 168;
        }
        // 下限 5s：仅防忙循环；生产默认 10 分钟，演练可临时调短
        if (scanIntervalMs < 5_000L) {
            scanIntervalMs = 5_000L;
        }
        if (batchSize <= 0) {
            batchSize = 100;
        }
    }

}