package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.stock.Stock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * {@link StockGateway} 实现：DB 条件更新是防超卖的最终防线。
 */
@Repository
@RequiredArgsConstructor
public class StockGatewayImpl implements StockGateway {

    private final StockMapper stockMapper;

    @Override
    public Stock findById(Long skuId) {
        StockDO entity = stockMapper.selectById(skuId);
        if (entity == null) {
            return null;
        }
        return new Stock(entity.getSkuId(), entity.getSkuName(), entity.getTotalStock(), entity.getAvailableStock());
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
}
