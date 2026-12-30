package com.lion.orderplatform.order.adapter.mq;

import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.order.app.OrderServiceI;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 消费延迟消息：订单超时检查（PENDING_PAYMENT 且已过期 -> 取消并释放库存）。
 * 处理逻辑幂等（t_consumed_message + 状态条件更新），重复投递安全。
 */
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(topic = Topics.ORDER_TIMEOUT_CHECK, consumerGroup = "order-timeout-consumer-group")
public class OrderTimeoutConsumer implements RocketMQListener<String> {

    private final OrderServiceI orderService;

    @Override
    public void onMessage(String message) {
        orderService.handleTimeout(message);
    }
}
