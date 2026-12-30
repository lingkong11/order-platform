package com.lion.orderplatform.common.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.enums.OutboxStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Outbox 入队：在业务事务内调用，只写库不投递，保证「业务落库」与「消息可投递」原子。
 */
@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxMapper outboxMapper;
    private final ObjectMapper objectMapper;

    /** 写入一条待投递消息，返回 messageId。 */
    public String enqueue(String topic, Object payload) {
        String messageId = UUID.randomUUID().toString();
        OutboxEntity entity = new OutboxEntity();
        entity.setMessageId(messageId);
        entity.setTopic(topic);
        entity.setPayload(serialize(payload));
        entity.setStatus(OutboxStatus.PENDING.name());
        entity.setRetryCount(0);
        LocalDateTime now = LocalDateTime.now();
        entity.setNextRetryAt(now);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        outboxMapper.insert(entity);
        return messageId;
    }

    private String serialize(Object payload) {
        if (payload instanceof String s) {
            return s;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize outbox payload", e);
        }
    }
}
