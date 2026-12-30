package com.lion.orderplatform.payment.infrastructure.mq;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.common.enums.OutboxStatus;
import com.lion.orderplatform.common.outbox.OutboxEntity;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/** Outbox 投递器（payment-service）：把 ORDER_PAID 等事件可靠投递到 RocketMQ。 */
@Component
@RequiredArgsConstructor
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxMapper outboxMapper;
    private final RocketMQTemplate rocketMQTemplate;

    @Value("${outbox.max-retry:5}")
    private int maxRetry;

    @Value("${outbox.base-backoff-seconds:5}")
    private int baseBackoffSeconds;

    @Scheduled(fixedDelayString = "${outbox.relay-interval-ms:2000}")
    public void relay() {
        List<OutboxEntity> pending = outboxMapper.selectList(new LambdaQueryWrapper<OutboxEntity>()
                .eq(OutboxEntity::getStatus, OutboxStatus.PENDING.name())
                .le(OutboxEntity::getNextRetryAt, LocalDateTime.now())
                .orderByAsc(OutboxEntity::getId)
                .last("LIMIT 50"));

        for (OutboxEntity entity : pending) {
            try {
                rocketMQTemplate.syncSend(entity.getTopic(), entity.getPayload());
                outboxMapper.update(null, new LambdaUpdateWrapper<OutboxEntity>()
                        .eq(OutboxEntity::getId, entity.getId())
                        .eq(OutboxEntity::getStatus, OutboxStatus.PENDING.name())
                        .set(OutboxEntity::getStatus, OutboxStatus.SENT.name())
                        .set(OutboxEntity::getUpdatedAt, LocalDateTime.now()));
            } catch (Exception e) {
                handleFailure(entity, e);
            }
        }
    }

    private void handleFailure(OutboxEntity entity, Exception e) {
        int retry = (entity.getRetryCount() == null ? 0 : entity.getRetryCount()) + 1;
        LambdaUpdateWrapper<OutboxEntity> wrapper = new LambdaUpdateWrapper<OutboxEntity>()
                .eq(OutboxEntity::getId, entity.getId())
                .set(OutboxEntity::getUpdatedAt, LocalDateTime.now());

        if (retry > maxRetry) {
            wrapper.set(OutboxEntity::getStatus, OutboxStatus.DEAD.name())
                    .set(OutboxEntity::getRetryCount, retry);
            log.error("Outbox message {} exceeded max retry, marked DEAD: {}",
                    entity.getMessageId(), e.getMessage());
        } else {
            long backoff = (long) baseBackoffSeconds * (1L << Math.min(retry - 1, 10));
            wrapper.set(OutboxEntity::getRetryCount, retry)
                    .set(OutboxEntity::getNextRetryAt, LocalDateTime.now().plusSeconds(backoff));
            log.warn("Outbox message {} send failed ({}), retry #{} in {}s",
                    entity.getMessageId(), e.getMessage(), retry, backoff);
        }
        outboxMapper.update(null, wrapper);
    }
}
