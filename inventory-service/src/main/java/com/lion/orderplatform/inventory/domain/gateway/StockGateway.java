package com.lion.orderplatform.inventory.domain.gateway;

import com.lion.orderplatform.inventory.domain.stock.Stock;

/**
 * 库存仓储（DB 为最终事实来源）。
 */
public interface StockGateway {

    /** 按 SKU 查询库存；不存在返回 null。 */
    Stock findById(Long skuId);

    /** DB 条件扣减：仅当 available_stock >= qty 时扣减，返回是否成功（CAS）。 */
    boolean deduct(Long skuId, int qty);

    /** DB 回补可用库存（释放预扣时调用）。 */
    void restore(Long skuId, int qty);
}
