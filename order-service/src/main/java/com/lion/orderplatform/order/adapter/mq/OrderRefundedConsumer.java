package com.lion.orderplatform.order.adapter.mq;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.dto.OrderRefundedEvent;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.order.app.OrderServiceI;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 消费退款成功事件（payment-service 通过 outbox 投递）：反序列化 + 委托应用服务。
 */
@Component
@RocketMQMessageListener(topic = Topics.ORDER_REFUNDED, consumerGroup = "order-refunded-consumer-group")
public class OrderRefundedConsumer implements RocketMQListener<String> {

    private final ObjectMapper objectMapper;
    private final OrderServiceI orderService;

    public OrderRefundedConsumer(ObjectMapper objectMapper, OrderServiceI orderService) {
        this.objectMapper = objectMapper;
        this.orderService = orderService;
    }

    @Override
    public void onMessage(String message) {
        try {
            OrderRefundedEvent event = objectMapper.readValue(message, OrderRefundedEvent.class);
            orderService.handleRefunded(event);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid ORDER_REFUNDED payload: " + message, e);
        }
    }
}
