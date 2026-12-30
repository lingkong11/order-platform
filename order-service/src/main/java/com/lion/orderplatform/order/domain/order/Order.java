package com.lion.orderplatform.order.domain.order;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.OrderStatus;

import java.time.LocalDateTime;
import java.util.ArrayList;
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

    /** 原价总额（分，优惠前） */
    private final Money originalAmount;
    /** 总优惠金额（分，满减 + 券） */
    private final Money discountAmount;
    /** 使用的用户券 ID（未使用券为 null） */
    private final Long userCouponId;

    private OrderStatus status;
    /** 已退款金额（分） */
    private long refundedAmount;

    public Order(Long id, String orderNo, Long userId, Money totalAmount, OrderStatus status,
                 LocalDateTime expireAt, LocalDateTime createdAt, List<OrderItem> items) {
        this(id, orderNo, userId, totalAmount, status, expireAt, createdAt, items, 0L);
    }

    public Order(Long id, String orderNo, Long userId, Money totalAmount, OrderStatus status,
                 LocalDateTime expireAt, LocalDateTime createdAt, List<OrderItem> items, long refundedAmount) {
        this(id, orderNo, userId, totalAmount, status, expireAt, createdAt, items, refundedAmount,
                totalAmount, Money.zero(), null);
    }

    public Order(Long id, String orderNo, Long userId, Money totalAmount, OrderStatus status,
                 LocalDateTime expireAt, LocalDateTime createdAt, List<OrderItem> items, long refundedAmount,
                 Money originalAmount, Money discountAmount, Long userCouponId) {
        this.id = id;
        this.orderNo = orderNo;
        this.userId = userId;
        this.totalAmount = totalAmount;
        this.status = status;
        this.expireAt = expireAt;
        this.createdAt = createdAt;
        this.items = items == null ? List.of() : List.copyOf(items);
        this.refundedAmount = refundedAmount;
        this.originalAmount = originalAmount == null ? totalAmount : originalAmount;
        this.discountAmount = discountAmount == null ? Money.zero() : discountAmount;
        this.userCouponId = userCouponId;
    }

    /** 工厂方法：创建一笔初始状态为 CREATED 的订单（无优惠），总金额由明细汇总。 */
    public static Order create(Long id, String orderNo, Long userId, List<OrderItem> items,
                               LocalDateTime createdAt, LocalDateTime expireAt) {
        Money total = Money.zero();
        for (OrderItem item : items) {
            total = total.plus(item.subtotal());
        }
        return new Order(id, orderNo, userId, total, OrderStatus.CREATED, expireAt, createdAt, items);
    }

    /**
     * 工厂方法：按价格计算结果创建订单（价格快照）：totalAmount = 应付金额，明细带每行分摊折扣。
     */
    public static Order createWithPricing(Long id, String orderNo, Long userId, List<OrderItem> items,
                                          Pricing pricing, Long userCouponId,
                                          LocalDateTime createdAt, LocalDateTime expireAt) {
        List<OrderItem> priced = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            priced.add(items.get(i).withDiscount(pricing.itemDiscounts().get(i)));
        }
        return new Order(id, orderNo, userId, Money.of(pricing.payableAmount()), OrderStatus.CREATED,
                expireAt, createdAt, priced, 0L,
                Money.of(pricing.originalAmount()), Money.of(pricing.discountAmount()), userCouponId);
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

    public Money originalAmount() {
        return originalAmount;
    }

    public Money discountAmount() {
        return discountAmount;
    }

    public Long userCouponId() {
        return userCouponId;
    }
}
