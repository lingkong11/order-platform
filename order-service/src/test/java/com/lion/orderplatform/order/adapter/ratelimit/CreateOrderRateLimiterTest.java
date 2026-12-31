package com.lion.orderplatform.order.adapter.ratelimit;

import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreateOrderRateLimiterTest {

    /** Sentinel 规则/计数是 JVM 级全局静态状态：每个用例用独立资源名隔离。 */
    private static String newResource() {
        return "order:create:test:" + UUID.randomUUID();
    }

    @AfterEach
    void clearRules() {
        FlowRuleManager.loadRules(List.of());
    }

    @Test
    @DisplayName("阈值内：QPS=100 时连续 10 次放行")
    void withinLimit_passes() {
        CreateOrderRateLimiter limiter = CreateOrderRateLimiter.forResource(newResource(), 100);
        for (int i = 0; i < 10; i++) {
            assertTrue(limiter.tryAcquire());
        }
    }

    @Test
    @DisplayName("超过阈值：QPS=1 时同秒内后续请求被限流（快速失败）")
    void overLimit_blocks() {
        CreateOrderRateLimiter limiter = CreateOrderRateLimiter.forResource(newResource(), 1);
        int passed = 0;
        int blocked = 0;
        // 200ms 内打满：默认滑动窗口 1s，窗口内至多放行 1 次（跨秒边界最多 2 次）
        long deadline = System.nanoTime() + 200_000_000L;
        while (System.nanoTime() < deadline) {
            if (limiter.tryAcquire()) {
                passed++;
            } else {
                blocked++;
            }
        }
        assertTrue(passed >= 1, "first request should pass, got passed=" + passed + " blocked=" + blocked);
        assertTrue(passed <= 2, "at most one (or two across a second boundary) may pass, got " + passed);
        assertTrue(blocked >= 1, "subsequent requests in the same second should be blocked");
        assertEquals(true, passed + blocked > 0);
    }

    @Test
    @DisplayName("限流只影响同一资源：另一资源名不受影响")
    void rulesAreScopedByResource() {
        CreateOrderRateLimiter tight = CreateOrderRateLimiter.forResource(newResource(), 1);
        CreateOrderRateLimiter loose = CreateOrderRateLimiter.forResource(newResource(), 100);
        assertTrue(tight.tryAcquire());
        assertFalse(tight.tryAcquire(), "second call within the same second is blocked");
        for (int i = 0; i < 5; i++) {
            assertTrue(loose.tryAcquire());
        }
    }
}
