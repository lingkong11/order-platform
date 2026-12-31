package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.common.dto.OrderCreatedEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.OrderAssembler;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.config.OrderProperties;
import com.lion.orderplatform.order.domain.gateway.IdempotencyGateway;
import com.lion.orderplatform.order.domain.gateway.IdempotencyRecord;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.coupon.UserCoupon;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.OrderItem;
import com.lion.orderplatform.order.domain.order.PriceCalculator;
import com.lion.orderplatform.order.domain.order.Pricing;
import com.lion.orderplatform.order.domain.order.ShardRouter;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 创建订单用例：校验 → 幂等检查 → 落单 → 预扣库存 → 推进状态（CAS）→ 写 Outbox → 记录幂等键。
 * 失败补偿：预扣成功后任何失败都会释放已预扣的库存。
 */
@Component
@RequiredArgsConstructor
public class CreateOrderCmdExe {

    private static final Logger log = LoggerFactory.getLogger(CreateOrderCmdExe.class);

    private final OrderGateway orderGateway;
    private final IdempotencyGateway idempotencyGateway;
    private final InventoryGateway inventoryGateway;
    private final OutboxService outboxService;
    private final RocketMQTemplate rocketMQTemplate;
    private final OrderProperties orderProperties;
    private final UserCouponGateway userCouponGateway;

    @Transactional(rollbackFor = Exception.class)
    public OrderDTO execute(CreateOrderCmd cmd) {
        validate(cmd);
        String key = normalizeKey(cmd.getIdempotencyKey());

        if (key != null) {
            IdempotencyRecord record = idempotencyGateway.find(key);
            if (record != null) {
                if (record.orderNo() == null) {
                    // 同一 key 的请求仍在处理中（或上次事务尚未提交）
                    throw new BizException(ErrorCode.B_IDEMPOTENT_CONFLICT);
                }
                Order existing = orderGateway.findByOrderNo(record.orderNo());
                if (existing == null) {
                    throw new BizException(ErrorCode.B_ORDER_NOT_FOUND);
                }
                return OrderAssembler.toDTO(existing);
            }
        }

        List<OrderItem> items = toDomainItems(cmd);
        String orderNo = ShardRouter.newOrderNo(cmd.getUserId()); // O<两位分片>-<雪花ID>
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = now.plusMinutes(orderProperties.getExpireMinutes());

        // 优惠券校验（归属 / 未使用 / 未过期 / 门槛）→ 价格计算（纯函数，与试算共用）
        UserCoupon coupon = resolveCoupon(cmd, items, now);
        Pricing pricing = new PriceCalculator().calculate(items, coupon == null ? null
                : new PriceCalculator.CouponSpec(coupon.amount(), coupon.threshold()));

        Order order = Order.createWithPricing(SnowflakeIdGenerator.id(), orderNo, cmd.getUserId(), items,
                pricing, coupon == null ? null : coupon.id(), now, expireAt);
        orderGateway.save(order);

        // 券核销：CAS（并发同一张券只成功一次），失败则抛异常回滚整个事务
        if (coupon != null && !userCouponGateway.markUsed(coupon.id(), cmd.getUserId(), orderNo)) {
            throw new BizException(ErrorCode.B_COUPON_ALREADY_USED);
        }

        boolean reserved = false;
        try {
            // 1) 预扣库存（失败抛 BizException / SysException -> 事务回滚）
            inventoryGateway.reserve(orderNo, items);
            reserved = true;

            // 2) 状态推进：CREATED -> PENDING_PAYMENT（条件更新，CAS；成功时同事务写状态流水）
            order.markPendingPayment();
            if (!orderGateway.updateStatus(orderNo, OrderStatus.CREATED, OrderStatus.PENDING_PAYMENT,
                    StatusChangeReason.CREATE)) {
                throw new BizException(ErrorCode.B_ORDER_STATUS_INVALID);
            }

            // 3) 本地消息表：与业务同事务写入
            outboxService.enqueue(Topics.ORDER_CREATED,
                    new OrderCreatedEvent(orderNo, cmd.getUserId(), order.totalAmount().cents()));

            // 4) 幂等记录：唯一索引兜底并发重复请求（冲突时由 Controller 捕获并重查）
            if (key != null) {
                idempotencyGateway.record(key, orderNo);
            }
        } catch (RuntimeException e) {
            if (reserved) {
                safeRelease(orderNo);
            }
            throw e;
        }

        // 5) 事务提交后发送延迟消息（超时检查）；发送失败由定时兜底任务补齐
        scheduleTimeoutMessage(orderNo, orderProperties.getExpireMinutes() * 60L);

        return OrderAssembler.toDTO(order);
    }

    // ---------------------------------------------------------------- helpers

    private void validate(CreateOrderCmd cmd) {
        if (cmd == null || cmd.getUserId() == null || cmd.getItems() == null || cmd.getItems().isEmpty()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "userId and items are required");
        }
        for (CreateOrderCmd.OrderItemCmd item : cmd.getItems()) {
            if (item == null || item.skuId() == null || item.qty() == null || item.qty() <= 0
                    || item.price() == null || item.price() < 0) {
                throw new BizException(ErrorCode.B_BAD_REQUEST, "invalid order item");
            }
        }
    }

    private UserCoupon resolveCoupon(CreateOrderCmd cmd, List<OrderItem> items, LocalDateTime now) {
        if (cmd.getUserCouponId() == null) {
            return null;
        }
        UserCoupon coupon = userCouponGateway.find(cmd.getUserCouponId());
        if (coupon == null) {
            throw new BizException(ErrorCode.B_COUPON_NOT_FOUND);
        }
        long original = items.stream().mapToLong(i -> i.subtotal().cents()).sum();
        if (!coupon.isUsableBy(cmd.getUserId(), original, now)) {
            throw new BizException(ErrorCode.B_COUPON_NOT_USABLE);
        }
        return coupon;
    }

    private List<OrderItem> toDomainItems(CreateOrderCmd cmd) {
        return cmd.getItems().stream()
                .map(i -> new OrderItem(i.skuId(), i.skuName(), Money.of(i.price()), i.qty()))
                .toList();
    }

    private String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.length() > 64) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "Idempotency-Key too long (max 64)");
        }
        return trimmed;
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
            inventoryGateway.release(orderNo);
        } catch (Exception e) {
            log.warn("Compensation release failed for order {}: {}", orderNo, e.getMessage());
        }
    }
}