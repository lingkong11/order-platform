package com.lion.orderplatform.common;

/**
 * 业务异常：预期内的业务拒绝（库存不足、状态非法…），由全局异常处理器转换为 {@link Result}，HTTP 400/409。
 */
public class BizException extends RuntimeException {

    private final String code;

    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.getMessage());
    }

    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.code = errorCode.getCode();
    }

    public String getCode() {
        return code;
    }
}
