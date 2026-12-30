package com.lion.orderplatform.order.adapter.mq;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.order.app.OrderServiceI;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 消费支付成功事件（payment-service 通过 outbox 投递）：只做反序列化 + 委托应用服务。
 */
@Component
@RocketMQMessageListener(topic = Topics.ORDER_PAID, consumerGroup = "order-paid-consumer-group")
public class OrderPaidConsumer implements RocketMQListener<String> {

    private final ObjectMapper objectMapper;
    private final OrderServiceI orderService;

    public OrderPaidConsumer(ObjectMapper objectMapper, OrderServiceI orderService) {
        this.objectMapper = objectMapper;
        this.orderService = orderService;
    }

    @Override
    public void onMessage(String message) {
        try {
            OrderPaidMessage paidMessage = objectMapper.readValue(message, OrderPaidMessage.class);
            orderService.handlePaid(paidMessage);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid ORDER_PAID payload: " + message, e);
        }
    }
}
