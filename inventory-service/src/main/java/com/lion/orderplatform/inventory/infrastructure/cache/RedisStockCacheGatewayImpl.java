package com.lion.orderplatform.inventory.infrastructure.cache;

import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.stock.StockDeductOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * {@link StockCacheGateway} 的 Redis Lua 实现：
 * 预扣脚本返回 1=扣减成功 / 0=库存不足 / -1=key 不存在（降级 DB）；回补失败只记日志。
 */
@Repository
public class RedisStockCacheGatewayImpl implements StockCacheGateway {

    private static final Logger log = LoggerFactory.getLogger(RedisStockCacheGatewayImpl.class);
    private static final String STOCK_KEY_PREFIX = "stock:";

    private static final DefaultRedisScript<Long> DEDUCT_SCRIPT =
            new DefaultRedisScript<>(loadScript("lua/stock_deduct.lua"), Long.class);
    private static final DefaultRedisScript<Long> REFUND_SCRIPT =
            new DefaultRedisScript<>(loadScript("lua/stock_refund.lua"), Long.class);

    private final StringRedisTemplate stringRedisTemplate;

    public RedisStockCacheGatewayImpl(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Override
    public StockDeductOutcome tryDeduct(Long skuId, int qty) {
        Long result;
        try {
            result = stringRedisTemplate.execute(DEDUCT_SCRIPT, List.of(stockKey(skuId)), String.valueOf(qty));
        } catch (Exception e) {
            // Redis 不可用 -> 降级为纯 DB 条件更新（DB 是最终事实来源，不超卖）
            log.warn("Redis stock deduct failed for sku {} qty {}: {}", skuId, qty, e.getMessage());
            return StockDeductOutcome.NO_KEY;
        }
        if (result != null && result == 0L) {
            return StockDeductOutcome.INSUFFICIENT;
        }
        if (result != null && result == 1L) {
            return StockDeductOutcome.DEDUCTED;
        }
        // -1 或 null：key 不存在 -> 降级为纯 DB 条件更新
        return StockDeductOutcome.NO_KEY;
    }

    @Override
    public void refund(Long skuId, int qty) {
        try {
            stringRedisTemplate.execute(REFUND_SCRIPT, List.of(stockKey(skuId)), String.valueOf(qty));
        } catch (Exception e) {
            log.warn("Redis refund failed for sku {} qty {}: {}", skuId, qty, e.getMessage());
        }
    }

    @Override
    public Long readAvailable(Long skuId) {
        try {
            String value = stringRedisTemplate.opsForValue().get(stockKey(skuId));
            if (value == null) {
                return null;
            }
            return Long.parseLong(value.trim());
        } catch (Exception e) {
            log.warn("Redis stock read failed for sku {}: {}", skuId, e.getMessage());
            return null;
        }
    }

    private static String stockKey(Long skuId) {
        return STOCK_KEY_PREFIX + skuId;
    }

    private static String loadScript(String path) {
        try (InputStream in = RedisStockCacheGatewayImpl.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Lua script not found: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load lua script: " + path, e);
        }
    }
}
