package com.lion.orderplatform.order.app.dto;

import lombok.Data;

import java.util.List;

/**
 * 创建订单命令（HTTP 请求体；Idempotency-Key 由 Controller 从请求头注入）。
 */
@Data
public class CreateOrderCmd {

    private Long userId;
    private List<OrderItemCmd> items;

    /** 幂等键（来自请求头 Idempotency-Key，不由请求体反序列化）。 */
    private String idempotencyKey;

    public record OrderItemCmd(Long skuId, String skuName, Long price, Integer qty) {
    }
}
