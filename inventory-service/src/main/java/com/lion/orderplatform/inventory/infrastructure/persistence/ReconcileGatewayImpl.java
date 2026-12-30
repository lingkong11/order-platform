package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.inventory.domain.gateway.ReconcileGateway;
import com.lion.orderplatform.inventory.domain.stock.ReconcileDiff;
import com.lion.orderplatform.inventory.domain.stock.ReconcileStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * {@link ReconcileGateway} 实现：t_reconcile_diff。
 */
@Repository
@RequiredArgsConstructor
public class ReconcileGatewayImpl implements ReconcileGateway {

    private final ReconcileDiffMapper reconcileDiffMapper;

    @Override
    public ReconcileDiff find(String bizType, String bizId) {
        ReconcileDiffDO entity = reconcileDiffMapper.selectOne(new LambdaQueryWrapper<ReconcileDiffDO>()
                .eq(ReconcileDiffDO::getBizType, bizType)
                .eq(ReconcileDiffDO::getBizId, bizId)
                .last("LIMIT 1"));
        return entity == null ? null : toDomain(entity);
    }

    @Override
    public List<ReconcileDiff> findAll() {
        return reconcileDiffMapper.selectList(new LambdaQueryWrapper<ReconcileDiffDO>()
                        .orderByDesc(ReconcileDiffDO::getUpdatedAt))
                .stream()
                .map(ReconcileGatewayImpl::toDomain)
                .toList();
    }

    @Override
    public void save(ReconcileDiff diff) {
        ReconcileDiffDO entity = new ReconcileDiffDO();
        entity.setId(diff.id());
        entity.setBizType(diff.bizType());
        entity.setBizId(diff.bizId());
        entity.setExpected(diff.expected());
        entity.setActual(diff.actual());
        entity.setDiff(diff.diff());
        entity.setStatus(diff.status().name());
        entity.setCreatedAt(diff.createdAt());
        entity.setUpdatedAt(diff.updatedAt());
        reconcileDiffMapper.insert(entity);
    }

    @Override
    public void update(ReconcileDiff diff) {
        reconcileDiffMapper.update(null, new LambdaUpdateWrapper<ReconcileDiffDO>()
                .eq(ReconcileDiffDO::getId, diff.id())
                .set(ReconcileDiffDO::getExpected, diff.expected())
                .set(ReconcileDiffDO::getActual, diff.actual())
                .set(ReconcileDiffDO::getDiff, diff.diff())
                .set(ReconcileDiffDO::getStatus, diff.status().name())
                .set(ReconcileDiffDO::getUpdatedAt, LocalDateTime.now()));
    }

    private static ReconcileDiff toDomain(ReconcileDiffDO entity) {
        return new ReconcileDiff(
                entity.getId(),
                entity.getBizType(),
                entity.getBizId(),
                entity.getExpected(),
                entity.getActual(),
                ReconcileStatus.valueOf(entity.getStatus()),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
