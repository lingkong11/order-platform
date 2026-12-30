package com.lion.orderplatform.order.domain.gateway;

import com.lion.orderplatform.order.domain.order.OrderStatusLog;

import java.util.List;

/**
 * 订单状态流水读写。
 */
public interface OrderStatusLogGateway {

    /** 追加一条流水（与状态变更同一事务调用）。 */
    void append(OrderStatusLog log);

    /** 按订单号查询流水，按发生时间正序。 */
    List<OrderStatusLog> findByOrderNo(String orderNo);
}
