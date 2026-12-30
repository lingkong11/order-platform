package com.lion.orderplatform.order.infrastructure.mq;

import com.lion.orderplatform.common.outbox.OutboxEntity;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import com.lion.orderplatform.order.config.OrderProperties;
import com.lion.orderplatform.order.testsupport.H2Db;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

/**
 * Outbox 投递故障注入（H2 真实 outbox 表 + mock RocketMQ）：
 * 验证投递失败 -> 指数退避重试 -> 超限 DEAD -> 恢复后成功投递 SENT。
 */
class OutboxRelayFailureTest {

    private static H2Db db;
    private static OutboxMapper outboxMapper;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("order_outbox_relay")
                .registerMappers(OutboxMapper.class)
                .runScript("h2/schema.sql");
        outboxMapper = db.mapper(OutboxMapper.class);
    }

    @AfterAll
    static void closeDb() {
        db.close();
    }

    @BeforeEach
    void resetData() {
        db.exec("DELETE FROM t_outbox");
        db.exec("INSERT INTO t_outbox (message_id, topic, payload, status, retry_count, next_retry_at, created_at, updated_at) "
                + "VALUES ('M1', 'ORDER_CREATED', '{\"orderNo\":\"O1\"}', 'PENDING', 0, DATEADD('SECOND', -1, CURRENT_TIMESTAMP), "
                + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    private static OutboxRelay relay(RocketMQTemplate mq, int maxRetry, int baseBackoffSeconds) {
        OrderProperties props = new OrderProperties();
        props.getOutbox().setMaxRetry(maxRetry);
        props.getOutbox().setBaseBackoffSeconds(baseBackoffSeconds);
        return new OutboxRelay(outboxMapper, mq, props);
    }

    private static Map<String, Object> row() {
        return db.query("SELECT status, retry_count, next_retry_at FROM t_outbox WHERE message_id = 'M1'").get(0);
    }

    @Test
    @DisplayName("MQ 不可用：投递失败 -> retry_count+1、仍 PENDING、next_retry_at 按退避推后")
    void relay_mqDown_schedulesRetryWithBackoff() {
        RocketMQTemplate mq = mock(RocketMQTemplate.class);
        doThrow(new RuntimeException("MQ broker unavailable")).when(mq).syncSend(anyString(), anyString());

        relay(mq, 5, 5).relay();

        Map<String, Object> row = row();
        assertEquals("PENDING", row.get("status"));
        assertEquals(1, ((Number) row.get("retry_count")).intValue());
        LocalDateTime nextRetryAt = ((java.sql.Timestamp) row.get("next_retry_at")).toLocalDateTime();
        assertTrue(nextRetryAt.isAfter(LocalDateTime.now()), "next_retry_at should be pushed into the future");
    }

    @Test
    @DisplayName("连续失败超过 max-retry -> 标记 DEAD，不再重试")
    void relay_exceedsMaxRetry_marksDead() {
        db.exec("UPDATE t_outbox SET retry_count = 5 WHERE message_id = 'M1'");
        RocketMQTemplate mq = mock(RocketMQTemplate.class);
        doThrow(new RuntimeException("MQ broker unavailable")).when(mq).syncSend(anyString(), anyString());

        relay(mq, 5, 5).relay();

        Map<String, Object> row = row();
        assertEquals("DEAD", row.get("status"));
        assertEquals(6, ((Number) row.get("retry_count")).intValue());

        // 已 DEAD 的消息不会再被扫描投递
        Mockito.clearInvocations(mq);
        relay(mq, 5, 5).relay();
        Mockito.verifyNoInteractions(mq);
    }

    @Test
    @DisplayName("MQ 恢复后：下一轮 relay 成功投递 -> SENT")
    void relay_afterRecovery_marksSent() {
        db.exec("UPDATE t_outbox SET retry_count = 2, next_retry_at = DATEADD('SECOND', -1, CURRENT_TIMESTAMP) WHERE message_id = 'M1'");
        RocketMQTemplate mq = mock(RocketMQTemplate.class);

        relay(mq, 5, 5).relay();

        Map<String, Object> row = row();
        assertEquals("SENT", row.get("status"));
        assertEquals(2, ((Number) row.get("retry_count")).intValue());
        Mockito.verify(mq).syncSend("ORDER_CREATED", "{\"orderNo\":\"O1\"}");
    }

    @Test
    @DisplayName("未到 next_retry_at 的消息不会被提前投递")
    void relay_skipsMessagesNotDueYet() {
        db.exec("UPDATE t_outbox SET next_retry_at = DATEADD('MINUTE', 10, CURRENT_TIMESTAMP) WHERE message_id = 'M1'");
        RocketMQTemplate mq = mock(RocketMQTemplate.class);

        relay(mq, 5, 5).relay();

        assertEquals("PENDING", row().get("status"));
        Mockito.verifyNoInteractions(mq);
    }
}
