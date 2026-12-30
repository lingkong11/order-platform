package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.inventory.domain.gateway.StockBucketGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * {@link StockBucketGateway} 实现：桶内条件扣减（行锁只落在单个桶上）。
 */
@Repository
@RequiredArgsConstructor
public class StockBucketGatewayImpl implements StockBucketGateway {

    private final StockBucketMapper bucketMapper;

    @Override
    public List<Integer> bucketNos(Long skuId) {
        return bucketMapper.selectList(new LambdaQueryWrapper<StockBucketDO>()
                        .eq(StockBucketDO::getSkuId, skuId)
                        .orderByAsc(StockBucketDO::getBucketNo))
                .stream()
                .map(StockBucketDO::getBucketNo)
                .toList();
    }

    @Override
    public boolean deduct(Long skuId, int bucketNo, int qty) {
        int updated = bucketMapper.update(null, new LambdaUpdateWrapper<StockBucketDO>()
                .eq(StockBucketDO::getSkuId, skuId)
                .eq(StockBucketDO::getBucketNo, bucketNo)
                .ge(StockBucketDO::getAvailableStock, qty)
                .setSql("available_stock = available_stock - " + qty));
        return updated == 1;
    }

    @Override
    public void restore(Long skuId, int bucketNo, int qty) {
        bucketMapper.update(null, new LambdaUpdateWrapper<StockBucketDO>()
                .eq(StockBucketDO::getSkuId, skuId)
                .eq(StockBucketDO::getBucketNo, bucketNo)
                .setSql("available_stock = available_stock + " + qty));
    }
}
