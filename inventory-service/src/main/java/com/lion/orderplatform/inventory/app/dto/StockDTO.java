package com.lion.orderplatform.inventory.app.dto;

/** 库存 DTO。 */
public record StockDTO(Long skuId, String skuName, Integer totalStock, Integer availableStock) {
}
