package com.lion.orderplatform.inventory.infrastructure.cache;

import com.lion.orderplatform.inventory.domain.stock.StockDeductOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisStockCacheGatewayImplTest {

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    private RedisStockCacheGatewayImpl gateway;

    @BeforeEach
    void setUp() {
        gateway = new RedisStockCacheGatewayImpl(stringRedisTemplate);
    }

    private void luaReturns(Long value) {
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(value);
    }

    @Test
    @DisplayName("tryDeduct: Lua 返回 1 -> DEDUCTED")
    void tryDeduct_deducted() {
        luaReturns(1L);
        assertEquals(StockDeductOutcome.DEDUCTED, gateway.tryDeduct(1L, 2));
    }

    @Test
    @DisplayName("tryDeduct: Lua 返回 0 -> INSUFFICIENT")
    void tryDeduct_insufficient() {
        luaReturns(0L);
        assertEquals(StockDeductOutcome.INSUFFICIENT, gateway.tryDeduct(1L, 2));
    }

    @Test
    @DisplayName("tryDeduct: Lua 返回 -1 -> NO_KEY（降级 DB）")
    void tryDeduct_noKeyWhenMinusOne() {
        luaReturns(-1L);
        assertEquals(StockDeductOutcome.NO_KEY, gateway.tryDeduct(1L, 2));
    }

    @Test
    @DisplayName("tryDeduct: Lua 返回 null -> NO_KEY（降级 DB）")
    void tryDeduct_noKeyWhenNull() {
        luaReturns(null);
        assertEquals(StockDeductOutcome.NO_KEY, gateway.tryDeduct(1L, 2));
    }

    @Test
    @DisplayName("tryDeduct: Redis 异常 -> 降级 NO_KEY（不抛异常）")
    void tryDeduct_redisDownDegradesToNoKey() {
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), anyString()))
                .thenThrow(new RuntimeException("connection refused"));

        assertEquals(StockDeductOutcome.NO_KEY, gateway.tryDeduct(1L, 2));
    }

    @Test
    @DisplayName("refund: Redis 异常被吞掉，不影响主流程")
    void refund_swallowsException() {
        when(stringRedisTemplate.execute(any(RedisScript.class), anyList(), anyString()))
                .thenThrow(new RuntimeException("redis down"));

        assertDoesNotThrow(() -> gateway.refund(1L, 2));
    }

    @Test
    @DisplayName("readAvailable: 读取 stock:{sku} 数值；key 缺失或异常返回 null")
    void readAvailable() {
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(stringRedisTemplate.opsForValue()).thenReturn(ops);
        when(ops.get("stock:1")).thenReturn("12");
        assertEquals(12L, gateway.readAvailable(1L));

        when(ops.get("stock:2")).thenReturn(null);
        assertNull(gateway.readAvailable(2L));

        when(ops.get("stock:3")).thenThrow(new RuntimeException("redis down"));
        assertNull(gateway.readAvailable(3L));
    }
}
