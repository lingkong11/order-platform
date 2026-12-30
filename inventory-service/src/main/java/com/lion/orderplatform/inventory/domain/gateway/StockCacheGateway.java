package com.lion.orderplatform.inventory.domain.gateway;

import com.lion.orderplatform.inventory.domain.stock.StockDeductOutcome;

/**
 * 库存缓存（Redis）能力：预扣与回补；实现方负责 Lua 执行与异常降级。
 */
public interface StockCacheGateway {

    /** 预扣：返回 DEDUCTED / INSUFFICIENT / NO_KEY（key 不存在或 Redis 不可用 → NO_KEY，调用方降级 DB）。 */
    StockDeductOutcome tryDeduct(Long skuId, int qty);

    /** 回补：失败只记日志，不抛异常（与主流程解耦）。 */
    void refund(Long skuId, int qty);

    /** 读取缓存中的可用库存（对账用）；key 不存在或 Redis 异常返回 null。 */
    Long readAvailable(Long skuId);
}
