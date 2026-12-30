package com.lion.orderplatform.inventory.domain.gateway;

import java.util.List;

/**
 * 热点库存分桶（t_stock_bucket）：把单行库存拆成 N 个桶，降低热点行锁竞争。
 */
public interface StockBucketGateway {

    /** 某 SKU 的桶号列表（升序）。 */
    List<Integer> bucketNos(Long skuId);

    /** 桶内条件扣减：仅当该桶 available_stock >= qty 时扣减。 */
    boolean deduct(Long skuId, int bucketNo, int qty);

    /** 回补到指定桶。 */
    void restore(Long skuId, int bucketNo, int qty);
}
