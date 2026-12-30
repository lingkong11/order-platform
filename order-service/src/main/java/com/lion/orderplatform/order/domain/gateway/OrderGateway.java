package com.lion.orderplatform.order.domain.gateway;

import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;

import java.util.List;

/**
 * 订单仓储（domain 层定义接口，infrastructure 提供实现）。
 */
public interface OrderGateway {

    /** 新增订单（含明细）。 */
    void save(Order order);

    /** 按订单号查询（含明细）；不存在返回 null。 */
    Order findByOrderNo(String orderNo);

    /**
     * 条件更新状态（CAS）：仅当当前状态等于 {@code from} 时才更新为 {@code to}；
     * 更新成功时在同一事务内写一条状态流水（原因 {@code reason}）。
     *
     * @return true = 更新成功（影响 1 行）；false = 状态已不是期望值（不写流水）
     */
    boolean updateStatus(String orderNo, OrderStatus from, OrderStatus to, StatusChangeReason reason);

    /** 按用户分页查询（创建时间倒序），每页最多 100 条。 */
    List<Order> listByUser(Long userId, int page, int size);

    /** 查询已过期且仍为 PENDING_PAYMENT 的订单（扫描兜底用）。 */
    List<Order> findExpiredPending(int limit);
}
