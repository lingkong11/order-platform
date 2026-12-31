package com.lion.orderplatform.order.domain.gateway;

import java.time.LocalDateTime;

/**
 * 订单归档仓储（domain 定义，infrastructure 实现）。
 */
public interface OrderArchiveGateway {

    /**
     * 归档一批：把「终态（COMPLETED / CANCELLED / REFUNDED）且 updated_at 早于 cutoff」的订单及其明细，
     * 在同一个本地事务内写入归档表并从主表删除。
     *
     * @param cutoff 归档截止时间（早于它的终态订单才搬）
     * @param limit  本批最多搬多少单
     * @return 实际搬走的订单数（0 表示没有可归档的）
     */
    int archiveBatch(LocalDateTime cutoff, int limit);
}
