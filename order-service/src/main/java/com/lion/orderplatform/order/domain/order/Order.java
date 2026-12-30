package com.lion.orderplatform.order.domain.order;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.OrderStatus;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单聚合根：状态迁移只能在聚合内部完成（{@link #markPendingPayment()} / {@link #markPaid()} / {@link #cancel()}），
 * 非法迁移抛 {@link BizException}。并发安全由 Gateway 的条件更新（CAS）保证。
 */
public class Order {

    private final Long id;
    private final String orderNo;
    private final Long userId;
    private final Money totalAmount;
    private final LocalDateTime expireAt;
    private final LocalDateTime createdAt;
    private final List<OrderItem> items;

    private OrderStatus status;
    /** 已退款金额（分） */
    private long refundedAmount;

    public Order(Long id, String orderNo, Long userId, Money totalAmount, OrderStatus status,
                 LocalDateTime expireAt, LocalDateTime createdAt, List<OrderItem> items) {
        this(id, orderNo, userId, totalAmount, status, expireAt, createdAt, items, 0L);
    }

    public Order(Long id, String orderNo, Long userId, Money totalAmount, OrderStatus status,
                 LocalDateTime expireAt, LocalDateTime createdAt, List<OrderItem> items, long refundedAmount) {
        this.id = id;
        this.orderNo = orderNo;
        this.userId = userId;
        this.totalAmount = totalAmount;
        this.status = status;
        this.expireAt = expireAt;
        this.createdAt = createdAt;
        this.items = items == null ? List.of() : List.copyOf(items);
        this.refundedAmount = refundedAmount;
    }

    /** 工厂方法：创建一笔初始状态为 CREATED 的订单，总金额由明细汇总。 */
    public static Order create(Long id, String orderNo, Long userId, List<OrderItem> items,
                               LocalDateTime createdAt, LocalDateTime expireAt) {
        Money total = Money.zero();
        for (OrderItem item : items) {
            total = total.plus(item.subtotal());
        }
        return new Order(id, orderNo, userId, total, OrderStatus.CREATED, expireAt, createdAt, items);
    }

    public void markPendingPayment() {
        transitionTo(OrderStatus.PENDING_PAYMENT);
    }

    public void markPaid() {
        transitionTo(OrderStatus.PAID);
    }

    public void cancel() {
        transitionTo(OrderStatus.CANCELLED);
    }

    /**
     * 应用一笔退款（仅 PAID 状态）：累计已退金额，累计等于应付金额时迁移为 REFUNDED（全额退款）。
     * 超出应付金额抛 {@code B_REFUND_AMOUNT_EXCEEDED}。
     */
    public void applyRefund(long refundAmount) {
        if (refundAmount <= 0) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "refund amount must be positive");
        }
        if (status != OrderStatus.PAID) {
            throw new BizException(ErrorCode.B_ORDER_STATUS_INVALID, "only PAID order can be refunded");
        }
        if (refundedAmount + refundAmount > totalAmount.cents()) {
            throw new BizException(ErrorCode.B_REFUND_AMOUNT_EXCEEDED);
        }
        refundedAmount += refundAmount;
        if (refundedAmount == totalAmount.cents()) {
            transitionTo(OrderStatus.REFUNDED);
        }
    }

    private void transitionTo(OrderStatus target) {
        if (!status.canTransitionTo(target)) {
            throw new BizException(ErrorCode.B_ORDER_STATUS_INVALID);
        }
        this.status = target;
    }

    public Long id() {
        return id;
    }

    public String orderNo() {
        return orderNo;
    }

    public Long userId() {
        return userId;
    }

    public Money totalAmount() {
        return totalAmount;
    }

    public OrderStatus status() {
        return status;
    }

    public LocalDateTime expireAt() {
        return expireAt;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    public List<OrderItem> items() {
        return items;
    }

    public long refundedAmount() {
        return refundedAmount;
    }
}
