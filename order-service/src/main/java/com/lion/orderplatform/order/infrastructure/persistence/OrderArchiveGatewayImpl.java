package com.lion.orderplatform.order.infrastructure.persistence;

import com.lion.orderplatform.order.domain.gateway.OrderArchiveGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 归档实现：单批在同一个本地事务内完成「insert into archive select ... + delete 主表」，
 * 失败整批回滚，不会出现「已从主表删除但归档表没写入」。
 */
@Repository
@RequiredArgsConstructor
public class OrderArchiveGatewayImpl implements OrderArchiveGateway {

    private final OrderArchiveMapper orderArchiveMapper;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int archiveBatch(LocalDateTime cutoff, int limit) {
        List<String> orderNos = orderArchiveMapper.findArchivable(cutoff, limit);
        if (orderNos.isEmpty()) {
            return 0;
        }
        LocalDateTime archivedAt = LocalDateTime.now();
        orderArchiveMapper.archiveOrders(orderNos, archivedAt);
        orderArchiveMapper.archiveItems(orderNos, archivedAt);
        orderArchiveMapper.deleteItems(orderNos);
        return orderArchiveMapper.deleteOrders(orderNos);
    }
}
