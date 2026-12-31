package com.lion.orderplatform.order.infrastructure.mq;

import com.lion.orderplatform.common.outbox.OutboxMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxGaugeTest {

    @Mock
    private OutboxMapper outboxMapper;

    @Test
    @DisplayName("collect: outbox.messages{status} 反映 PENDING / SENT / DEAD 数量")
    void collect_setsGaugesByStatus() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        OutboxGauge gauge = new OutboxGauge(outboxMapper, registry);
        gauge.init();
        // 枚举顺序：PENDING, SENT, DEAD
        when(outboxMapper.selectCount(any())).thenReturn(3L, 5L, 1L);

        gauge.collect();

        assertEquals(3.0, registry.get("outbox.messages").tag("status", "PENDING").gauge().value());
        assertEquals(5.0, registry.get("outbox.messages").tag("status", "SENT").gauge().value());
        assertEquals(1.0, registry.get("outbox.messages").tag("status", "DEAD").gauge().value());
    }
}
