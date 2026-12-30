package com.lion.orderplatform.inventory.domain.stock;

/**
 * Redis 预扣的三态结果：扣减成功 / 库存不足 / key 不存在（降级为纯 DB 条件更新）。
 */
public enum StockDeductOutcome {
    DEDUCTED,
    INSUFFICIENT,
    NO_KEY
}
