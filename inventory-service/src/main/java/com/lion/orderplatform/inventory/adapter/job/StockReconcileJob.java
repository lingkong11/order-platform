package com.lion.orderplatform.inventory.adapter.job;

import com.lion.orderplatform.inventory.app.InventoryServiceI;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 库存对账定时任务：比对 DB 权威库存与 Redis 缓存，差异写入 t_reconcile_diff（默认每 5 分钟）。
 */
@Component
@RequiredArgsConstructor
public class StockReconcileJob {

    private static final Logger log = LoggerFactory.getLogger(StockReconcileJob.class);

    private final InventoryServiceI inventoryService;

    @Scheduled(fixedDelayString = "${inventory.reconcile-interval-ms:300000}")
    public void run() {
        try {
            inventoryService.reconcileStock();
        } catch (Exception e) {
            log.error("Stock reconcile job failed: {}", e.getMessage(), e);
        }
    }
}
