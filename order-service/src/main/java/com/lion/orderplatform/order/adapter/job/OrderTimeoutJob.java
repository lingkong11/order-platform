package com.lion.orderplatform.order.adapter.job;

import com.lion.orderplatform.order.app.executor.command.HandleOrderTimeoutCmdExe;
import com.lion.orderplatform.order.app.executor.query.ExpiredOrdersQryExe;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 超时关单兜底任务：延迟消息可能丢失（MQ 不可用 / 消息过期），定时扫描已过期未支付订单，
 * 复用 {@link HandleOrderTimeoutCmdExe} 的幂等逻辑。
 */
@Component
@RequiredArgsConstructor
public class OrderTimeoutJob {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutJob.class);
    private static final int BATCH_LIMIT = 100;

    private final ExpiredOrdersQryExe expiredOrdersQryExe;
    private final HandleOrderTimeoutCmdExe handleOrderTimeoutCmdExe;

    @Scheduled(fixedDelayString = "${order.timeout-scan-interval-ms:10000}")
    public void scan() {
        for (String orderNo : expiredOrdersQryExe.execute(BATCH_LIMIT)) {
            try {
                handleOrderTimeoutCmdExe.execute(orderNo);
            } catch (Exception e) {
                log.warn("Timeout scan failed for order {}: {}", orderNo, e.getMessage());
            }
        }
    }
}
