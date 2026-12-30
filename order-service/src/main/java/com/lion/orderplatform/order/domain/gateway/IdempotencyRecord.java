package com.lion.orderplatform.order.domain.gateway;

/**
 * 幂等记录领域对象：{@code orderNo == null} 表示该键已占位但请求仍在处理中（或上次失败了）。
 */
public record IdempotencyRecord(String key, String orderNo) {
}
