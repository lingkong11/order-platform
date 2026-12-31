package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.order.domain.gateway.OrderArchiveGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 归档执行器：把终态且超过保留期的订单搬到归档表。
 *
 * <p>每批 {@code order.archive.batch-size}（默认 500）单、各批独立事务（由 gateway 的 {@code @Transactional} 开启），
 * 一轮最多 {@code order.archive.max-batches-per-run}（默认 20）批，避免一次跑太久长时间占用连接/锁。</p>
 */
@Component
public class ArchiveOrdersCmdExe {

    private static final Logger log = LoggerFactory.getLogger(ArchiveOrdersCmdExe.class);

    private final OrderArchiveGateway orderArchiveGateway;
    private final int retentionDays;
    private final int batchSize;
    private final int maxBatchesPerRun;

    public ArchiveOrdersCmdExe(OrderArchiveGateway orderArchiveGateway,
                               @Value("${order.archive.retention-days:90}") int retentionDays,
                               @Value("${order.archive.batch-size:500}") int batchSize,
                               @Value("${order.archive.max-batches-per-run:20}") int maxBatchesPerRun) {
        this.orderArchiveGateway = orderArchiveGateway;
        this.retentionDays = retentionDays;
        this.batchSize = batchSize;
        this.maxBatchesPerRun = maxBatchesPerRun;
    }

    /** @return 本轮实际归档的订单数 */
    public int execute() {
        LocalDateTime cutoff = LocalDateTime.now().minusDays(retentionDays);
        int total = 0;
        for (int i = 0; i < maxBatchesPerRun; i++) {
            int moved = orderArchiveGateway.archiveBatch(cutoff, batchSize);
            total += moved;
            if (moved < batchSize) {
                break; // 已经搬完
            }
        }
        if (total > 0) {
            log.info("Archived {} orders older than {}", total, cutoff);
        }
        return total;
    }
}
