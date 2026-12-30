package com.lion.orderplatform.common;

/**
 * 业务错误码。5 位数字：1-2 位为领域（40 订单 / 42 库存 / 43 支付 / 50 系统），后 3 位为具体错误。
 */
public enum ErrorCode {

    OK(0, "OK"),

    BAD_REQUEST(40000, "Bad request"),
    IDEMPOTENT_CONFLICT(40900, "Idempotent request conflict, please retry"),

    ORDER_NOT_FOUND(41001, "Order not found"),
    ORDER_STATUS_INVALID(41002, "Order status does not allow this operation"),

    STOCK_NOT_FOUND(42001, "Stock not found"),
    STOCK_INSUFFICIENT(42002, "Stock insufficient"),
    RESERVATION_NOT_FOUND(42003, "Stock reservation not found"),
    RESERVATION_RELEASED(42004, "Stock reservation already released"),

    PAYMENT_NOT_FOUND(43001, "Payment not found"),

    INTERNAL_ERROR(50000, "Internal error");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
