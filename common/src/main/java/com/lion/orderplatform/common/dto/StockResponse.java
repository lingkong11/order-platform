package com.lion.orderplatform.common.dto;

/** 库存查询响应。 */
public record StockResponse(Long skuId, String skuName, Integer totalStock, Integer availableStock) {
}
