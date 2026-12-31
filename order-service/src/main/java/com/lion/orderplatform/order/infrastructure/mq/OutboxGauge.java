package com.lion.orderplatform.order.infrastructure.mq;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lion.orderplatform.common.enums.OutboxStatus;
import com.lion.orderplatform.common.outbox.OutboxEntity;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Outbox 积压指标：outbox.messages{status=PENDING|SENT|DEAD}（每 10s 采集一次）。
 * PENDING 数 = 待投递积压，DEAD 数 = 死信数（需告警）。
 */
@Component
@RequiredArgsConstructor
public class OutboxGauge {

    private final OutboxMapper outboxMapper;
    private final MeterRegistry meterRegistry;
    private final Map<OutboxStatus, AtomicLong> values = new EnumMap<>(OutboxStatus.class);

    @PostConstruct
    void init() {
        for (OutboxStatus status : OutboxStatus.values()) {
            AtomicLong holder = new AtomicLong(0L);
            AtomicLong registered = meterRegistry.gauge("outbox.messages", List.of(Tag.of("status", status.name())), holder);
            values.put(status, registered == null ? holder : registered);
        }
    }

    @Scheduled(fixedDelayString = "${order.outbox.metrics-interval-ms:10000}")
    public void collect() {
        for (OutboxStatus status : OutboxStatus.values()) {
            Long count = outboxMapper.selectCount(new LambdaQueryWrapper<OutboxEntity>()
                    .eq(OutboxEntity::getStatus, status.name()));
            values.get(status).set(count == null ? 0L : count);
        }
    }
}
