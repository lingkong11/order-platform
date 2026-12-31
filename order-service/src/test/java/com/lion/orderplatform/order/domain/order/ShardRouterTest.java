package com.lion.orderplatform.order.domain.order;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShardRouterTest {

    @Test
    @DisplayName("同一用户总是路由到同一分片；负数 userId 也合法")
    void sameUserSameShard() {
        assertEquals(ShardRouter.shardOfUser(1001L), ShardRouter.shardOfUser(1001L));
        assertEquals(0, ShardRouter.shardOfUser(64L));
        assertEquals(0, ShardRouter.shardOfUser(-64L));
        assertTrue(ShardRouter.shardOfUser(-1L) >= 0 && ShardRouter.shardOfUser(-1L) < ShardRouter.SHARD_COUNT);
    }

    @Test
    @DisplayName("64 个分片都能被用到（分布均匀）")
    void distributionCoversAllShards() {
        Set<Integer> shards = new HashSet<>();
        for (long userId = 1; userId <= ShardRouter.SHARD_COUNT; userId++) {
            shards.add(ShardRouter.shardOfUser(userId));
        }
        assertEquals(ShardRouter.SHARD_COUNT, shards.size());
    }

    @Test
    @DisplayName("订单号内嵌分片位：O<两位分片>-<雪花ID>，可解析回同一分片")
    void orderNoEmbedsShard() {
        long userId = 1001L;
        String orderNo = ShardRouter.newOrderNo(userId);
        assertTrue(orderNo.matches("O\\d{2}-\\d+"), "unexpected orderNo format: " + orderNo);
        assertEquals(ShardRouter.shardOfUser(userId), ShardRouter.shardOfOrderNo(orderNo));
        assertEquals(ShardRouter.shardOfUser(userId), ShardRouter.route(orderNo, null));
    }

    @Test
    @DisplayName("旧格式订单号（无分片位）解析返回 null，路由回退到 userId")
    void legacyOrderNoFallsBackToUserId() {
        assertNull(ShardRouter.shardOfOrderNo("O1234567890123"));
        assertNull(ShardRouter.shardOfOrderNo("O99-123"));   // 分片号越界
        assertNull(ShardRouter.shardOfOrderNo("X07-123"));
        assertNull(ShardRouter.shardOfOrderNo(null));
        assertEquals(ShardRouter.shardOfUser(1001L), ShardRouter.route("O1234567890123", 1001L));
    }

    @Test
    @DisplayName("没有任何分片信息时抛异常（调用方应改为广播查询）")
    void cannotRouteWithoutInfo() {
        assertThrows(IllegalArgumentException.class, () -> ShardRouter.route("O1234567890123", null));
    }
}
