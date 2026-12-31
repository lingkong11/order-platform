package com.lion.orderplatform.order.bench;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.executor.command.CreateOrderCmdExe;
import com.lion.orderplatform.order.config.OrderProperties;
import com.lion.orderplatform.order.infrastructure.persistence.IdempotencyGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.IdempotentMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.OrderItemMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderStatusLogGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.OrderStatusLogMapper;
import com.lion.orderplatform.order.infrastructure.persistence.UserCouponGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.UserCouponMapper;
import com.lion.orderplatform.order.testsupport.FakeInventoryGateway;
import com.lion.orderplatform.order.testsupport.H2Db;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 进程内基准（下单主链路，H2 真实 SQL + 事务 + 真实 Mapper；库存为内存假实现、MQ 为 mock）：
 * 输出单线程 QPS / 延迟分位与 8 线程总吞吐，用于在无 Docker 环境给出可复现的量化基线。
 * 结果会打印到测试日志：[BENCH] 行。
 */
class OrderPathBenchmarkTest {

    private static H2Db db;
    private static CreateOrderCmdExe exe;
    private static FakeInventoryGateway inventory;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("order_path_bench")
                .registerMappers(OrderMapper.class, OrderItemMapper.class, OrderStatusLogMapper.class,
                        OutboxMapper.class, IdempotentMapper.class, UserCouponMapper.class)
                .runScript("h2/schema.sql");
        OrderStatusLogGatewayImpl logGateway = new OrderStatusLogGatewayImpl(db.mapper(OrderStatusLogMapper.class));
        OrderGatewayImpl orderGateway = new OrderGatewayImpl(db.mapper(OrderMapper.class), db.mapper(OrderItemMapper.class), logGateway);
        IdempotencyGatewayImpl idempotencyGateway = new IdempotencyGatewayImpl(db.mapper(IdempotentMapper.class));
        UserCouponGatewayImpl userCouponGateway = new UserCouponGatewayImpl(db.mapper(UserCouponMapper.class));
        OutboxService outboxService = new OutboxService(db.mapper(OutboxMapper.class), new ObjectMapper());
        inventory = new FakeInventoryGateway();
        exe = new CreateOrderCmdExe(orderGateway, idempotencyGateway, inventory, outboxService,
                mock(RocketMQTemplate.class), new OrderProperties(), userCouponGateway);
    }

    @AfterAll
    static void closeDb() {
        db.close();
    }

    private static CreateOrderCmd cmd() {
        CreateOrderCmd cmd = new CreateOrderCmd();
        cmd.setUserId(1001L);
        cmd.setItems(List.of(new CreateOrderCmd.OrderItemCmd(1L, "iPhone 16 128G", 599900L, 1)));
        return cmd;
    }

    @Test
    @DisplayName("基准报告：单线程 QPS/p50/p95/p99 + 8 线程吞吐（结果打印在测试输出 [BENCH] 行）")
    void printBaselineReport() throws Exception {
        for (int i = 0; i < 200; i++) {
            db.inTx(() -> exe.execute(cmd()));
        }

        int singleOps = 1000;
        long[] latencies = new long[singleOps];
        long start = System.nanoTime();
        for (int i = 0; i < singleOps; i++) {
            long t0 = System.nanoTime();
            db.inTx(() -> exe.execute(cmd()));
            latencies[i] = System.nanoTime() - t0;
        }
        long elapsed = System.nanoTime() - start;
        Arrays.sort(latencies);
        double singleQps = singleOps * 1_000_000_000.0 / elapsed;
        System.out.printf("[BENCH] single-thread: ops=%d elapsed=%.0fms qps=%.0f p50=%.2fms p95=%.2fms p99=%.2fms max=%.2fms%n",
                singleOps, elapsed / 1_000_000.0, singleQps,
                latencies[singleOps / 2] / 1_000_000.0,
                latencies[(int) (singleOps * 0.95)] / 1_000_000.0,
                latencies[(int) (singleOps * 0.99)] / 1_000_000.0,
                latencies[singleOps - 1] / 1_000_000.0);

        int threads = 8;
        int perThread = 200;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        java.util.Queue<Throwable> failures = new java.util.concurrent.ConcurrentLinkedQueue<>();
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                try {
                    startLatch.await();
                    for (int i = 0; i < perThread; i++) {
                        try {
                            db.inTx(() -> exe.execute(cmd()));
                        } catch (RuntimeException e) {
                            failures.add(e); // 记账，避免被 Future 吞掉导致断言只看得到“少了订单”
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        long cStart = System.nanoTime();
        startLatch.countDown();
        assertTrue(done.await(120, TimeUnit.SECONDS));
        long cElapsed = System.nanoTime() - cStart;
        pool.shutdownNow();
        int totalOps = threads * perThread;
        double concurrentQps = totalOps * 1_000_000_000.0 / cElapsed;
        System.out.printf("[BENCH] %d-thread: ops=%d elapsed=%.0fms qps=%.0f%n",
                threads, totalOps, cElapsed / 1_000_000.0, concurrentQps);

        assertTrue(singleQps > 0 && concurrentQps > 0);
        int orderCount = db.count("SELECT COUNT(*) FROM t_order");
        int expected = 200 + singleOps + totalOps - failures.size();
        if (!failures.isEmpty()) {
            System.out.printf("[BENCH] concurrent failures=%d first=%s%n", failures.size(), failures.peek());
        }
        assertEquals(expected, orderCount, "orders written must equal succeeded ops (failures=" + failures.size() + ")");
    }
}