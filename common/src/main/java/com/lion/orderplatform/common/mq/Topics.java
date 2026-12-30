package com.lion.orderplatform.common.mq;

/** MQ Topic 常量。 */
public final class Topics {

    /** 订单创建成功（outbox 投递） */
    public static final String ORDER_CREATED = "ORDER_CREATED";
    /** 延迟消息：订单超时检查 */
    public static final String ORDER_TIMEOUT_CHECK = "ORDER_TIMEOUT_CHECK";
    /** 订单已取消（outbox 投递） */
    public static final String ORDER_CANCELLED = "ORDER_CANCELLED";
    /** 支付成功事件（payment-service outbox 投递 -> order-service 消费） */
    public static final String ORDER_PAID = "ORDER_PAID";
    /** 订单已支付确认（outbox 投递） */
    public static final String ORDER_PAID_CONFIRMED = "ORDER_PAID_CONFIRMED";
    /** 退款成功事件（payment-service outbox 投递 -> order-service 消费） */
    public static final String ORDER_REFUNDED = "ORDER_REFUNDED";

    private Topics() {
    }
}
