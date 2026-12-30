package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.inventory.domain.gateway.ReconcileGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.stock.ReconcileDiff;
import com.lion.orderplatform.inventory.domain.stock.ReconcileStatus;
import com.lion.orderplatform.inventory.domain.stock.Stock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 库存对账：DB（权威）vs Redis 缓存。
 * 不一致 -> 写入/更新 OPEN 差异（每业务键一条）；恢复一致 -> OPEN 置 RESOLVED；Redis 无 key -> 跳过（视为未预热）。
 */
@Component
@RequiredArgsConstructor
public class ReconcileStockCmdExe {

    public static final String BIZ_TYPE = "STOCK";

    private final StockGateway stockGateway;
    private final StockCacheGateway stockCacheGateway;
    private final ReconcileGateway reconcileGateway;

    @Transactional(rollbackFor = Exception.class)
    public void execute() {
        for (Stock stock : stockGateway.findAll()) {
            Long actual = stockCacheGateway.readAvailable(stock.skuId());
            if (actual == null) {
                continue; // Redis 无 key（未预热 / 降级中）不记差异
            }
            long expected = stock.availableStock();
            String bizId = String.valueOf(stock.skuId());
            ReconcileDiff existing = reconcileGateway.find(BIZ_TYPE, bizId);
            LocalDateTime now = LocalDateTime.now();
            if (expected != actual) {
                if (existing == null) {
                    reconcileGateway.save(new ReconcileDiff(SnowflakeIdGenerator.id(), BIZ_TYPE, bizId,
                            expected, actual, ReconcileStatus.OPEN, now, now));
                } else {
                    reconcileGateway.update(new ReconcileDiff(existing.id(), BIZ_TYPE, bizId,
                            expected, actual, ReconcileStatus.OPEN, existing.createdAt(), now));
                }
            } else if (existing != null && existing.status() == ReconcileStatus.OPEN) {
                reconcileGateway.update(new ReconcileDiff(existing.id(), BIZ_TYPE, bizId,
                        expected, actual, ReconcileStatus.RESOLVED, existing.createdAt(), now));
            }
        }
    }
}
