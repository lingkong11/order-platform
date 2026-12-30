package com.lion.orderplatform.order.infrastructure.persistence;

import com.lion.orderplatform.common.consume.ConsumedMessageEntity;
import com.lion.orderplatform.common.consume.ConsumedMessageMapper;
import com.lion.orderplatform.order.domain.gateway.ProcessedMessageGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * {@link ProcessedMessageGateway} 实现：t_consumed_message 主键去重。
 */
@Repository
@RequiredArgsConstructor
public class ProcessedMessageGatewayImpl implements ProcessedMessageGateway {

    private final ConsumedMessageMapper consumedMessageMapper;

    @Override
    public boolean isProcessed(String messageId) {
        return consumedMessageMapper.selectById(messageId) != null;
    }

    @Override
    public void markProcessed(String messageId, String topic) {
        ConsumedMessageEntity entity = new ConsumedMessageEntity();
        entity.setMessageId(messageId);
        entity.setTopic(topic);
        entity.setConsumedAt(LocalDateTime.now());
        consumedMessageMapper.insert(entity);
    }
}
