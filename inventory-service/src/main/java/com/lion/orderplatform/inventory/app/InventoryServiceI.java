package com.lion.orderplatform.inventory.app;

import com.lion.orderplatform.inventory.app.dto.ReserveStockCmd;
import com.lion.orderplatform.inventory.app.dto.ReconcileDiffDTO;
import com.lion.orderplatform.inventory.app.dto.StockDTO;

import java.util.List;

public interface InventoryServiceI {

    /** 预扣库存：Redis Lua 原子扣减 + DB 条件更新；同一 orderNo+skuId 幂等。 */
    void reserve(ReserveStockCmd cmd);

    /** 确认扣减（支付成功）：RESERVED -> CONFIRMED，幂等。 */
    void confirm(String orderNo);

    /** 释放预扣（取消 / 超时）：RESERVED -> RELEASED，回补 Redis 与 DB 库存，幂等。 */
    void release(String orderNo);

    /** 全额退款回补：CONFIRMED -> RELEASED 并回补 Redis 与 DB 库存，幂等。 */
    void restock(String orderNo);

    StockDTO getStock(Long skuId);

    /** 库存对账：比对 DB 权威库存与 Redis 缓存，差异写入 t_reconcile_diff。 */
    void reconcileStock();

    List<ReconcileDiffDTO> listReconcileDiffs();
}
