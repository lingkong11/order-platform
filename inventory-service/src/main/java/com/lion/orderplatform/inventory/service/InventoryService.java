package com.lion.orderplatform.inventory.service;

import com.lion.orderplatform.common.dto.ReserveRequest;
import com.lion.orderplatform.common.dto.StockResponse;

public interface InventoryService {

    /** 预扣库存：Redis Lua 原子扣减 + DB 条件更新；同一 orderNo+skuId 幂等。 */
    void reserve(ReserveRequest request);

    /** 确认扣减（支付成功）：RESERVED -> CONFIRMED，幂等。 */
    void confirm(String orderNo);

    /** 释放预扣（取消 / 超时）：RESERVED -> RELEASED，回补 Redis 与 DB 库存，幂等。 */
    void release(String orderNo);

    StockResponse getStock(Long skuId);
}
