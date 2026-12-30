package com.lion.orderplatform.order.mq;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.entity.OrderEntity;
import com.lion.orderplatform.order.mapper.OrderMapper;
import com.lion.orderplatform.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 超时关单兜底任务：延迟消息可能丢失（MQ 不可用 / 消息过期），定时扫描已过期未支付订单，
 * 复用 {@link OrderService#handleTimeout(String)} 的幂等逻辑。
 */
@Component
@RequiredArgsConstructor
public class OrderTimeoutScanner {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutScanner.class);

    private final OrderMapper orderMapper;
    private final OrderService orderService;

    @Scheduled(fixedDelayString = "${order.timeout-scan-interval-ms:10000}")
    public void scan() {
        List<OrderEntity> expired = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getStatus, OrderStatus.PENDING_PAYMENT.name())
                .lt(OrderEntity::getExpireAt, LocalDateTime.now())
                .orderByAsc(OrderEntity::getExpireAt)
                .last("LIMIT 100"));

        for (OrderEntity order : expired) {
            try {
                orderService.handleTimeout(order.getOrderNo());
            } catch (Exception e) {
                log.warn("Timeout scan failed for order {}: {}", order.getOrderNo(), e.getMessage());
            }
        }
    }
}
