package com.lion.orderplatform.common.dto;

/** 只带订单号的内部请求（库存确认 / 释放）。 */
public record OrderNoRequest(String orderNo) {
}
