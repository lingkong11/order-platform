package com.lion.orderplatform.order.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.common.consume.ConsumedMessageEntity;
import com.lion.orderplatform.common.consume.ConsumedMessageMapper;
import com.lion.orderplatform.common.dto.CreateOrderRequest;
import com.lion.orderplatform.common.dto.OrderCancelledEvent;
import com.lion.orderplatform.common.dto.OrderCreatedEvent;
import com.lion.orderplatform.common.dto.OrderNoRequest;
import com.lion.orderplatform.common.dto.OrderPaidConfirmedEvent;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.dto.OrderResponse;
import com.lion.orderplatform.common.dto.ReserveRequest;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.config.OrderProperties;
import com.lion.orderplatform.order.entity.IdempotentEntity;
import com.lion.orderplatform.order.entity.OrderEntity;
import com.lion.orderplatform.order.entity.OrderItemEntity;
import com.lion.orderplatform.order.feign.InventoryClient;
import com.lion.orderplatform.order.mapper.IdempotentMapper;
import com.lion.orderplatform.order.mapper.OrderItemMapper;
import com.lion.orderplatform.order.mapper.OrderMapper;
import com.lion.orderplatform.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderServiceImpl.class);

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final IdempotentMapper idempotentMapper;
    private final ConsumedMessageMapper consumedMessageMapper;
    private final OutboxService outboxService;
    private final InventoryClient inventoryClient;
    private final RocketMQTemplate rocketMQTemplate;
    private final OrderProperties orderProperties;

    // ---------------------------------------------------------------- create

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OrderResponse createOrder(CreateOrderRequest request, String idempotencyKey) {
        validateCreateRequest(request);

        String key = normalizeKey(idempotencyKey);
        if (key != null) {
            IdempotentEntity existing = idempotentMapper.selectById(key);
            if (existing != null) {
                if (existing.getResultRef() != null) {
                    return getByOrderNo(existing.getResultRef());
                }
                // 同一 key 的请求仍在处理中（或上次事务尚未提交）
                throw new BizException(ErrorCode.IDEMPOTENT_CONFLICT);
            }
        }

        long totalAmount = calculateTotal(request);
        String orderNo = SnowflakeIdGenerator.no("O");
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = now.plusMinutes(orderProperties.getExpireMinutes());

        OrderEntity order = new OrderEntity();
        order.setId(SnowflakeIdGenerator.id());
        order.setOrderNo(orderNo);
        order.setUserId(request.userId());
        order.setTotalAmount(totalAmount);
        order.setStatus(OrderStatus.CREATED.name());
        order.setExpireAt(expireAt);
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orderMapper.insert(order);

        List<OrderItemEntity> items = new ArrayList<>();
        for (CreateOrderRequest.OrderItemRequest item : request.items()) {
            OrderItemEntity entity = new OrderItemEntity();
            entity.setId(SnowflakeIdGenerator.id());
            entity.setOrderNo(orderNo);
            entity.setSkuId(item.skuId());
            entity.setSkuName(item.skuName());
            entity.setPrice(item.price());
            entity.setQty(item.qty());
            orderItemMapper.insert(entity);
            items.add(entity);
        }

        List<ReserveRequest.ReserveItem> reserveItems = request.items().stream()
                .map(i -> new ReserveRequest.ReserveItem(i.skuId(), i.qty()))
                .toList();

        boolean reserved = false;
        try {
            // 1) 预扣库存（同步 Feign 调用；失败抛异常 -> 事务回滚）
            Result<Void> reserveResult = inventoryClient.reserve(new ReserveRequest(orderNo, reserveItems));
            if (reserveResult == null || reserveResult.code() != 0) {
                throw new BizException(ErrorCode.STOCK_INSUFFICIENT,
                        reserveResult == null ? "Inventory service unavailable" : reserveResult.message());
            }
            reserved = true;

            // 2) 状态推进到待支付（条件更新，依赖状态机）
            int updated = orderMapper.update(null, new LambdaUpdateWrapper<OrderEntity>()
                    .eq(OrderEntity::getOrderNo, orderNo)
                    .eq(OrderEntity::getStatus, OrderStatus.CREATED.name())
                    .set(OrderEntity::getStatus, OrderStatus.PENDING_PAYMENT.name())
                    .set(OrderEntity::getUpdatedAt, LocalDateTime.now()));
            if (updated != 1) {
                throw new BizException(ErrorCode.ORDER_STATUS_INVALID);
            }
            order.setStatus(OrderStatus.PENDING_PAYMENT.name());
            order.setUpdatedAt(LocalDateTime.now());

            // 3) 本地消息表：与业务同事务写入
            outboxService.enqueue(Topics.ORDER_CREATED,
                    new OrderCreatedEvent(orderNo, request.userId(), totalAmount));

            // 4) 幂等记录：唯一索引兜底并发重复请求（冲突时由 Controller 捕获并重查）
            if (key != null) {
                IdempotentEntity record = new IdempotentEntity();
                record.setIdemKey(key);
                record.setBizType("CREATE_ORDER");
                record.setResultRef(orderNo);
                record.setCreatedAt(LocalDateTime.now());
                idempotentMapper.insert(record);
            }
        } catch (RuntimeException e) {
            if (reserved) {
                safeRelease(orderNo);
            }
            throw e;
        }

        // 5) 事务提交后发送延迟消息（超时检查）；发送失败由定时兜底任务补齐
        scheduleTimeoutMessage(orderNo, orderProperties.getExpireMinutes() * 60L);

        return toResponse(order, items);
    }

    @Override
    public OrderResponse getByOrderNo(String orderNo) {
        OrderEntity order = selectByOrderNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        List<OrderItemEntity> items = orderItemMapper.selectList(
                new LambdaQueryWrapper<OrderItemEntity>().eq(OrderItemEntity::getOrderNo, orderNo));
        return toResponse(order, items);
    }

    @Override
    public OrderResponse findByIdempotentKey(String idempotencyKey) {
        IdempotentEntity existing = idempotentMapper.selectById(idempotencyKey);
        if (existing == null || existing.getResultRef() == null) {
            return null;
        }
        return getByOrderNo(existing.getResultRef());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OrderResponse cancel(String orderNo) {
        OrderEntity order = selectByOrderNo(orderNo);
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }
        if (!OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())
                && !OrderStatus.CREATED.name().equals(order.getStatus())) {
            throw new BizException(ErrorCode.ORDER_STATUS_INVALID);
        }

        int updated = orderMapper.update(null, new LambdaUpdateWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)
                .in(OrderEntity::getStatus, List.of(OrderStatus.CREATED.name(), OrderStatus.PENDING_PAYMENT.name()))
                .set(OrderEntity::getStatus, OrderStatus.CANCELLED.name())
                .set(OrderEntity::getUpdatedAt, LocalDateTime.now()));
        if (updated != 1) {
            throw new BizException(ErrorCode.ORDER_STATUS_INVALID);
        }

        inventoryClient.release(new OrderNoRequest(orderNo));
        outboxService.enqueue(Topics.ORDER_CANCELLED, new OrderCancelledEvent(orderNo, "USER_CANCEL"));
        return getByOrderNo(orderNo);
    }

    @Override
    public List<OrderResponse> listByUser(Long userId, int page, int size) {
        if (userId == null) {
            throw new BizException(ErrorCode.BAD_REQUEST, "userId is required");
        }
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);

        Page<OrderEntity> result = orderMapper.selectPage(new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<OrderEntity>()
                        .eq(OrderEntity::getUserId, userId)
                        .orderByDesc(OrderEntity::getCreatedAt));
        List<OrderEntity> records = result.getRecords();
        if (records.isEmpty()) {
            return List.of();
        }
        Map<String, List<OrderItemEntity>> itemsByOrder = orderItemMapper.selectList(
                        new LambdaQueryWrapper<OrderItemEntity>().in(OrderItemEntity::getOrderNo,
                                records.stream().map(OrderEntity::getOrderNo).toList()))
                .stream()
                .collect(Collectors.groupingBy(OrderItemEntity::getOrderNo));
        return records.stream()
                .map(o -> toResponse(o, itemsByOrder.getOrDefault(o.getOrderNo(), List.of())))
                .toList();
    }

    // ------------------------------------------------------------- timeout

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handleTimeout(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            return;
        }
        String consumedId = "timeout:" + orderNo;
        if (consumedMessageMapper.selectById(consumedId) != null) {
            return;
        }

        OrderEntity order = selectByOrderNo(orderNo);
        if (order == null) {
            markConsumed(consumedId, Topics.ORDER_TIMEOUT_CHECK);
            return;
        }
        if (!OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())) {
            // 已支付 / 已取消 -> 无需处理
            markConsumed(consumedId, Topics.ORDER_TIMEOUT_CHECK);
            return;
        }

        int updated = orderMapper.update(null, new LambdaUpdateWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)
                .eq(OrderEntity::getStatus, OrderStatus.PENDING_PAYMENT.name())
                .set(OrderEntity::getStatus, OrderStatus.CANCELLED.name())
                .set(OrderEntity::getUpdatedAt, LocalDateTime.now()));

        if (updated == 1) {
            // 释放库存；失败则抛异常回滚事务，由 MQ 重试
            inventoryClient.release(new OrderNoRequest(orderNo));
            outboxService.enqueue(Topics.ORDER_CANCELLED, new OrderCancelledEvent(orderNo, "TIMEOUT"));
            log.info("Order {} closed by timeout, stock released", orderNo);
        }
        markConsumed(consumedId, Topics.ORDER_TIMEOUT_CHECK);
    }

    // ---------------------------------------------------------------- paid

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handlePaid(OrderPaidMessage message) {
        if (message == null || message.orderNo() == null) {
            return;
        }
        String consumedId = message.messageId() != null
                ? message.messageId()
                : "paid:" + message.payNo();
        if (consumedMessageMapper.selectById(consumedId) != null) {
            return;
        }

        OrderEntity order = selectByOrderNo(message.orderNo());
        if (order == null) {
            throw new BizException(ErrorCode.ORDER_NOT_FOUND);
        }

        if (OrderStatus.PENDING_PAYMENT.name().equals(order.getStatus())) {
            int updated = orderMapper.update(null, new LambdaUpdateWrapper<OrderEntity>()
                    .eq(OrderEntity::getOrderNo, message.orderNo())
                    .eq(OrderEntity::getStatus, OrderStatus.PENDING_PAYMENT.name())
                    .set(OrderEntity::getStatus, OrderStatus.PAID.name())
                    .set(OrderEntity::getUpdatedAt, LocalDateTime.now()));
            if (updated == 1) {
                inventoryClient.confirm(new OrderNoRequest(message.orderNo()));
                outboxService.enqueue(Topics.ORDER_PAID_CONFIRMED,
                        new OrderPaidConfirmedEvent(message.orderNo(), message.payNo()));
                log.info("Order {} marked PAID (payNo={})", message.orderNo(), message.payNo());
            }
        }
        markConsumed(consumedId, Topics.ORDER_PAID);
    }

    // ------------------------------------------------------------- helpers

    private OrderEntity selectByOrderNo(String orderNo) {
        return orderMapper.selectOne(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getOrderNo, orderNo)
                .last("LIMIT 1"));
    }

    private OrderResponse toResponse(OrderEntity order, List<OrderItemEntity> items) {
        List<OrderResponse.OrderItemView> views = items.stream()
                .map(i -> new OrderResponse.OrderItemView(i.getSkuId(), i.getSkuName(), i.getPrice(), i.getQty()))
                .toList();
        return new OrderResponse(order.getId(), order.getOrderNo(), order.getUserId(), order.getTotalAmount(),
                order.getStatus(), order.getExpireAt(), order.getCreatedAt(), views);
    }

    private void markConsumed(String messageId, String topic) {
        ConsumedMessageEntity entity = new ConsumedMessageEntity();
        entity.setMessageId(messageId);
        entity.setTopic(topic);
        entity.setConsumedAt(LocalDateTime.now());
        consumedMessageMapper.insert(entity);
    }

    private void scheduleTimeoutMessage(String orderNo, long delaySeconds) {
        Runnable task = () -> {
            try {
                rocketMQTemplate.syncSendDelayTimeSeconds(Topics.ORDER_TIMEOUT_CHECK, orderNo, delaySeconds);
            } catch (Exception e) {
                log.warn("Failed to send timeout delay message for order {}: {}", orderNo, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private void safeRelease(String orderNo) {
        try {
            inventoryClient.release(new OrderNoRequest(orderNo));
        } catch (Exception e) {
            log.warn("Compensation release failed for order {}: {}", orderNo, e.getMessage());
        }
    }

    private void validateCreateRequest(CreateOrderRequest request) {
        if (request == null || request.userId() == null || request.items() == null || request.items().isEmpty()) {
            throw new BizException(ErrorCode.BAD_REQUEST, "userId and items are required");
        }
        for (CreateOrderRequest.OrderItemRequest item : request.items()) {
            if (item == null || item.skuId() == null || item.qty() == null || item.qty() <= 0
                    || item.price() == null || item.price() < 0) {
                throw new BizException(ErrorCode.BAD_REQUEST, "invalid order item");
            }
        }
    }

    private long calculateTotal(CreateOrderRequest request) {
        long total = 0L;
        for (CreateOrderRequest.OrderItemRequest item : request.items()) {
            total = Math.addExact(total, Math.multiplyExact(item.price(), (long) item.qty()));
        }
        return total;
    }

    private String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.length() > 64) {
            throw new BizException(ErrorCode.BAD_REQUEST, "Idempotency-Key too long (max 64)");
        }
        return trimmed;
    }
}
