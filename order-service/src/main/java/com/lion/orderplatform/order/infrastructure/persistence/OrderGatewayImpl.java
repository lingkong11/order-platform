package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.OrderItem;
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
    public boolean updateStatus(String orderNo, List<OrderStatus> expected, OrderStatus target) {
        int updated = orderMapper.update(null, new LambdaUpdateWrapper<OrderDO>()
                .eq(OrderDO::getOrderNo, orderNo)
                .in(OrderDO::getStatus, expected.stream().map(Enum::name).toList())
                .set(OrderDO::getStatus, target.name())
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
