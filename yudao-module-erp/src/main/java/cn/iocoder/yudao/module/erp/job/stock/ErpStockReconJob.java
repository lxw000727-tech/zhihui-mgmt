package cn.iocoder.yudao.module.erp.job.stock;

import cn.iocoder.yudao.module.erp.service.stock.ErpStockReconService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 库存对账巡检定时任务（Spring @Scheduled；项目未集成 Xxl-Job）
 *
 * 默认每天 02:30 执行，可通过 yudao.erp.stock-recon.cron 覆盖；
 * yudao.erp.stock-recon.enable=false 可关闭。
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "yudao.erp.stock-recon.enable", havingValue = "true", matchIfMissing = true)
public class ErpStockReconJob {

    @Resource
    private ErpStockReconService stockReconService;

    @Scheduled(cron = "${yudao.erp.stock-recon.cron:0 30 2 * * ?}")
    public void execute() {
        try {
            stockReconService.runOnce();
        } catch (Exception ex) {
            // 单批整体失败不回抛，避免调度线程中断；逐租户失败已在服务内捕获
            log.error("[stock-recon][定时巡检异常]", ex);
        }
    }

}