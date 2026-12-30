package com.lion.orderplatform.common;

/**
 * 统一响应结构：{code, message, data}。{@code code = "0"} 表示成功，其余为业务/系统错误码（见 {@link ErrorCode}）。
 */
public record Result<T>(String code, String message, T data) {

    public static final String SUCCESS_CODE = "0";

    public static <T> Result<T> ok(T data) {
        return new Result<>(SUCCESS_CODE, "OK", data);
    }

    public static Result<Void> ok() {
        return new Result<>(SUCCESS_CODE, "OK", null);
    }

    public static <T> Result<T> fail(ErrorCode errorCode) {
        return new Result<>(errorCode.getCode(), errorCode.getMessage(), null);
    }

    public static <T> Result<T> fail(String code, String message) {
        return new Result<>(code, message, null);
    }

    /** 是否成功（code = "0"）。 */
    public boolean isSuccess() {
        return SUCCESS_CODE.equals(code);
    }
}
