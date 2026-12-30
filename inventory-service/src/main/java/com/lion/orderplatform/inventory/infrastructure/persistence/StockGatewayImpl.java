package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.stock.Stock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * {@link StockGateway} 实现：DB 条件更新是防超卖的最终防线。
 * 分桶模式（bucket_count > 0）下可用库存取桶之和，单行 available_stock 不再变更（仅作初始总量）。
 */
@Repository
@RequiredArgsConstructor
public class StockGatewayImpl implements StockGateway {

    private final StockMapper stockMapper;
    private final StockBucketMapper bucketMapper;

    @Override
    public Stock findById(Long skuId) {
        StockDO entity = stockMapper.selectById(skuId);
        return entity == null ? null : toDomain(entity);
    }

    @Override
    public List<Stock> findAll() {
        return stockMapper.selectList(new LambdaQueryWrapper<>()).stream().map(this::toDomain).toList();
    }

    @Override
    public boolean deduct(Long skuId, int qty) {
        int updated = stockMapper.update(null, new LambdaUpdateWrapper<StockDO>()
                .eq(StockDO::getSkuId, skuId)
                .ge(StockDO::getAvailableStock, qty)
                .setSql("available_stock = available_stock - " + qty)
                .set(StockDO::getUpdatedAt, LocalDateTime.now()));
        return updated == 1;
    }

    @Override
    public void restore(Long skuId, int qty) {
        stockMapper.update(null, new LambdaUpdateWrapper<StockDO>()
                .eq(StockDO::getSkuId, skuId)
                .setSql("available_stock = available_stock + " + qty)
                .set(StockDO::getUpdatedAt, LocalDateTime.now()));
    }

    private Stock toDomain(StockDO entity) {
        int bucketCount = entity.getBucketCount() == null ? 0 : entity.getBucketCount();
        int available = bucketCount > 0 ? sumBuckets(entity.getSkuId()) : entity.getAvailableStock();
        return new Stock(entity.getSkuId(), entity.getSkuName(), entity.getTotalStock(), available, bucketCount);
    }

    private int sumBuckets(Long skuId) {
        return bucketMapper.selectList(new LambdaQueryWrapper<StockBucketDO>()
                        .eq(StockBucketDO::getSkuId, skuId))
                .stream()
                .mapToInt(b -> b.getAvailableStock() == null ? 0 : b.getAvailableStock())
                .sum();
    }
}
