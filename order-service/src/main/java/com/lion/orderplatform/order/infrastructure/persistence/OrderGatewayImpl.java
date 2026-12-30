package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.OrderStatusLogGateway;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.OrderItem;
import com.lion.orderplatform.order.domain.order.OrderStatusLog;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * {@link OrderGateway} 的 MyBatis-Plus 实现。
 */
@Repository
@RequiredArgsConstructor
public class OrderGatewayImpl implements OrderGateway {

    private final OrderMapper orderMapper;
    private final OrderItemMapper orderItemMapper;
    private final OrderStatusLogGateway orderStatusLogGateway;

    @Override
    public void save(Order order) {
        orderMapper.insert(OrderConverter.toDO(order));
        for (OrderItem item : order.items()) {
            orderItemMapper.insert(OrderConverter.toItemDO(order.orderNo(), item));
        }
    }

    @Override
    public Order findByOrderNo(String orderNo) {
        OrderDO orderDO = orderMapper.selectOne(new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getOrderNo, orderNo)
                .last("LIMIT 1"));
        if (orderDO == null) {
            return null;
        }
        List<OrderItemDO> items = orderItemMapper.selectList(new LambdaQueryWrapper<OrderItemDO>()
                .eq(OrderItemDO::getOrderNo, orderNo));
        return OrderConverter.toDomain(orderDO, items);
    }

    @Override
    public boolean updateStatus(String orderNo, OrderStatus from, OrderStatus to, StatusChangeReason reason) {
        LocalDateTime now = LocalDateTime.now();
        int updated = orderMapper.update(null, new LambdaUpdateWrapper<OrderDO>()
                .eq(OrderDO::getOrderNo, orderNo)
                .eq(OrderDO::getStatus, from.name())
                .set(OrderDO::getStatus, to.name())
                .set(OrderDO::getUpdatedAt, now));
        if (updated != 1) {
            return false;
        }
        // 状态变了就一定有流水：CAS 是否成功只有这里知道，所以流水与状态在同一事务内写入
        orderStatusLogGateway.append(new OrderStatusLog(
                SnowflakeIdGenerator.id(), orderNo, from, to, reason, now));
        return true;
    }

    @Override
    public boolean addRefundedAmount(String orderNo, long amount) {
        int updated = orderMapper.update(null, new LambdaUpdateWrapper<OrderDO>()
                .eq(OrderDO::getOrderNo, orderNo)
                .eq(OrderDO::getStatus, OrderStatus.PAID.name())
                .apply("refunded_amount + {0} <= total_amount", amount)
                .setSql("refunded_amount = refunded_amount + " + amount)
                .set(OrderDO::getUpdatedAt, LocalDateTime.now()));
        return updated == 1;
    }

    @Override
    public List<Order> listByUser(Long userId, int page, int size) {
        Page<OrderDO> result = orderMapper.selectPage(new Page<>(page, size),
                new LambdaQueryWrapper<OrderDO>()
                        .eq(OrderDO::getUserId, userId)
                        .orderByDesc(OrderDO::getCreatedAt));
        List<OrderDO> records = result.getRecords();
        if (records.isEmpty()) {
            return List.of();
        }
        Map<String, List<OrderItemDO>> itemsByOrder = orderItemMapper.selectList(
                        new LambdaQueryWrapper<OrderItemDO>().in(OrderItemDO::getOrderNo,
                                records.stream().map(OrderDO::getOrderNo).toList()))
                .stream()
                .collect(Collectors.groupingBy(OrderItemDO::getOrderNo));
        return records.stream()
                .map(o -> OrderConverter.toDomain(o, itemsByOrder.getOrDefault(o.getOrderNo(), List.of())))
                .toList();
    }

    @Override
    public List<Order> findExpiredPending(int limit) {
        List<OrderDO> expired = orderMapper.selectList(new LambdaQueryWrapper<OrderDO>()
                .eq(OrderDO::getStatus, OrderStatus.PENDING_PAYMENT.name())
                .lt(OrderDO::getExpireAt, LocalDateTime.now())
                .orderByAsc(OrderDO::getExpireAt)
                .last("LIMIT " + limit));
        return expired.stream().map(OrderConverter::toDomain).toList();
    }
}
