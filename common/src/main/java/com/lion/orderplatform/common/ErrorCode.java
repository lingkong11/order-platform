package com.lion.orderplatform.common;

/**
 * 业务/系统错误码（COLA 风格字符串语义码）。
 *
 * <p>约定：{@code B_} 表示业务错误（预期内，由 {@link BizException} 抛出，HTTP 400/409）；
 * {@code S_} 表示系统错误（非预期，由 {@link SysException} 抛出，HTTP 500）。
 * 错误码一经发布不删除、不改名，只能新增。</p>
 */
public enum ErrorCode {

    B_BAD_REQUEST("B_BAD_REQUEST", "请求参数不合法"),
    B_IDEMPOTENT_CONFLICT("B_IDEMPOTENT_CONFLICT", "幂等请求冲突，请重试"),

    B_ORDER_NOT_FOUND("B_ORDER_NOT_FOUND", "订单不存在"),
    B_ORDER_STATUS_INVALID("B_ORDER_STATUS_INVALID", "订单状态不允许该操作"),

    B_STOCK_NOT_FOUND("B_STOCK_NOT_FOUND", "库存记录不存在"),
    B_STOCK_INSUFFICIENT("B_STOCK_INSUFFICIENT", "库存不足"),
    B_RESERVATION_NOT_FOUND("B_RESERVATION_NOT_FOUND", "库存预扣记录不存在"),
    B_RESERVATION_RELEASED("B_RESERVATION_RELEASED", "库存预扣已释放"),

    B_PAYMENT_NOT_FOUND("B_PAYMENT_NOT_FOUND", "支付单不存在"),
    B_PAYMENT_STATUS_INVALID("B_PAYMENT_STATUS_INVALID", "支付单状态不允许该操作"),
    B_PAYMENT_AMOUNT_MISMATCH("B_PAYMENT_AMOUNT_MISMATCH", "支付金额与支付单/订单金额不一致"),
    B_SIGNATURE_INVALID("B_SIGNATURE_INVALID", "回调签名无效"),
    B_CALLBACK_EXPIRED("B_CALLBACK_EXPIRED", "回调已过期"),
    B_REFUND_AMOUNT_EXCEEDED("B_REFUND_AMOUNT_EXCEEDED", "退款金额超过可退金额"),

    B_COUPON_NOT_FOUND("B_COUPON_NOT_FOUND", "优惠券不存在"),
    B_COUPON_NOT_USABLE("B_COUPON_NOT_USABLE", "优惠券不可用"),
    B_COUPON_ALREADY_USED("B_COUPON_ALREADY_USED", "优惠券已被使用"),
    B_RATE_LIMITED("B_RATE_LIMITED", "请求过于频繁，请稍后再试"),

    S_DEPENDENCY_UNAVAILABLE("S_DEPENDENCY_UNAVAILABLE", "下游服务不可用"),
    S_INTERNAL_ERROR("S_INTERNAL_ERROR", "系统内部错误");

    private final String code;
    private final String message;

    ErrorCode(String code, String message) {
        this.code = code;
        this.message = message;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
