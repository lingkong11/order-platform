package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.domain.gateway.OrderStatusLogGateway;
import com.lion.orderplatform.order.domain.order.OrderStatusLog;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * {@link OrderStatusLogGateway} 实现：表 t_order_status_log，索引 (order_no, created_at) 服务「按单号正序查询」。
 */
@Repository
@RequiredArgsConstructor
public class OrderStatusLogGatewayImpl implements OrderStatusLogGateway {

    private final OrderStatusLogMapper orderStatusLogMapper;

    @Override
    public void append(OrderStatusLog log) {
        OrderStatusLogDO entity = new OrderStatusLogDO();
        entity.setId(log.id());
        entity.setOrderNo(log.orderNo());
        entity.setFromStatus(log.fromStatus() == null ? null : log.fromStatus().name());
        entity.setToStatus(log.toStatus().name());
        entity.setReason(log.reason().name());
        entity.setCreatedAt(log.createdAt());
        orderStatusLogMapper.insert(entity);
    }

    @Override
    public List<OrderStatusLog> findByOrderNo(String orderNo) {
        List<OrderStatusLogDO> rows = orderStatusLogMapper.selectList(new LambdaQueryWrapper<OrderStatusLogDO>()
                .eq(OrderStatusLogDO::getOrderNo, orderNo)
                .orderByAsc(OrderStatusLogDO::getCreatedAt)
                .orderByAsc(OrderStatusLogDO::getId));
        return rows.stream().map(OrderStatusLogGatewayImpl::toDomain).toList();
    }

    private static OrderStatusLog toDomain(OrderStatusLogDO entity) {
        OrderStatus from = entity.getFromStatus() == null ? null : OrderStatus.valueOf(entity.getFromStatus());
        return new OrderStatusLog(
                entity.getId(),
                entity.getOrderNo(),
                from,
                OrderStatus.valueOf(entity.getToStatus()),
                StatusChangeReason.valueOf(entity.getReason()),
                entity.getCreatedAt());
    }
}
