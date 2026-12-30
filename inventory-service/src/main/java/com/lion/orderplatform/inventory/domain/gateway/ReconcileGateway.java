package com.lion.orderplatform.inventory.domain.gateway;

import com.lion.orderplatform.inventory.domain.stock.ReconcileDiff;

import java.util.List;

/**
 * 对账差异仓储（t_reconcile_diff，uk(biz_type, biz_id) 每个业务键一条）。
 */
public interface ReconcileGateway {

    ReconcileDiff find(String bizType, String bizId);

    List<ReconcileDiff> findAll();

    void save(ReconcileDiff diff);

    /** 覆盖 expected/actual/status/updated_at。 */
    void update(ReconcileDiff diff);
}
