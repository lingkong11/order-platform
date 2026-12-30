package com.lion.orderplatform.inventory.domain.stock;

/**
 * 库存聚合：可用库存不变量（availableStock >= 0），扣减与回补通过 Gateway 的条件更新落库。
 */
public class Stock {

    private final Long skuId;
    private final String skuName;
    private final int totalStock;
    private final int availableStock;
    /** 分桶数：0 = 单行模式（直接更新 t_stock）；> 0 = 分桶模式（可用库存为桶之和） */
    private final int bucketCount;

    public Stock(Long skuId, String skuName, int totalStock, int availableStock) {
        this(skuId, skuName, totalStock, availableStock, 0);
    }

    public Stock(Long skuId, String skuName, int totalStock, int availableStock, int bucketCount) {
        if (availableStock < 0 || availableStock > totalStock) {
            throw new IllegalArgumentException("invalid stock: available=" + availableStock + ", total=" + totalStock);
        }
        this.skuId = skuId;
        this.skuName = skuName;
        this.totalStock = totalStock;
        this.availableStock = availableStock;
        this.bucketCount = bucketCount;
    }

    /** 可用库存是否足够预扣 qty 件。 */
    public boolean hasEnough(int qty) {
        return availableStock >= qty;
    }

    public Long skuId() {
        return skuId;
    }

    public String skuName() {
        return skuName;
    }

    public int totalStock() {
        return totalStock;
    }

    public int availableStock() {
        return availableStock;
    }

    public int bucketCount() {
        return bucketCount;
    }

    public boolean bucketed() {
        return bucketCount > 0;
    }
}
