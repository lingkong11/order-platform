package com.lion.orderplatform.order.domain.gateway;

/**
 * 消息消费去重（messageId 幂等）。
 */
public interface ProcessedMessageGateway {

    /** 该消息是否已成功处理过。 */
    boolean isProcessed(String messageId);

    /** 标记消息已处理（与业务同一事务）。 */
    void markProcessed(String messageId, String topic);
}
