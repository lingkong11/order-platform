package com.lion.orderplatform.common.dto;

import java.util.List;

/** 库存预扣 / 确认 / 释放请求体。 */
public record ReserveRequest(String orderNo, List<ReserveItem> items) {

    public record ReserveItem(Long skuId, Integer qty) {
    }
}
