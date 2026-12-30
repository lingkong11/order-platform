package com.lion.orderplatform.common;

/**
 * 系统异常：非预期的技术故障（依赖不可用、外部返回异常…），由全局异常处理器转换为 {@link Result}，HTTP 500。
 */
public class SysException extends RuntimeException {

    private final String code;

    public SysException(ErrorCode errorCode) {
        this(errorCode, errorCode.getMessage());
    }

    public SysException(ErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public SysException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.code = errorCode.getCode();
    }

    public String getCode() {
        return code;
    }
}
