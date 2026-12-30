package com.lion.orderplatform.order.concurrency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.consume.ConsumedMessageMapper;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.app.executor.command.HandleOrderPaidCmdExe;
import com.lion.orderplatform.order.app.executor.command.HandleOrderTimeoutCmdExe;
import com.lion.orderplatform.order.infrastructure.persistence.OrderGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.OrderItemMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderMapper;
import com.lion.orderplatform.order.infrastructure.persistence.OrderStatusLogGatewayImpl;
import com.lion.orderplatform.order.infrastructure.persistence.OrderStatusLogMapper;
import com.lion.orderplatform.order.infrastructure.persistence.ProcessedMessageGatewayImpl;
import com.lion.orderplatform.order.testsupport.FakeInventoryGateway;
import com.lion.orderplatform.order.testsupport.H2Db;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 支付成功事件 vs 超时关单 并发竞态（H2 真实 SQL + CAS）：
 * 同一笔 PENDING_PAYMENT 订单同时被支付事件与超时消息处理，只有一个状态迁移生效。
 */
class OrderPaidVsTimeoutConcurrencyTest {

    private static H2Db db;
    private static OrderGatewayImpl orderGateway;
    private static ProcessedMessageGatewayImpl processedMessageGateway;
    private static OutboxService outboxService;
    private static HandleOrderPaidCmdExe paidExe;
    private static HandleOrderTimeoutCmdExe timeoutExe;
    private static FakeInventoryGateway inventoryGateway;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("order_paid_vs_timeout")
                .registerMappers(OrderMapper.class, OrderItemMapper.class, OrderStatusLogMapper.class,
                        OutboxMapper.class, ConsumedMessageMapper.class)
                .runScript("h2/schema.sql");
        OrderStatusLogGatewayImpl logGateway = new OrderStatusLogGatewayImpl(db.mapper(OrderStatusLogMapper.class));
        orderGateway = new OrderGatewayImpl(db.mapper(OrderMapper.class), db.mapper(OrderItemMapper.class), logGateway);
        processedMessageGateway = new ProcessedMessageGatewayImpl(db.mapper(ConsumedMessageMapper.class));
        outboxService = new OutboxService(db.mapper(OutboxMapper.class), new ObjectMapper());
    }

    @AfterAll
    static void closeDb() {
        db.close();
    }

    @BeforeEach
    void resetData() {
        db.exec("DELETE FROM t_order_item");
        db.exec("DELETE FROM t_order_status_log");
        db.exec("DELETE FROM t_order");
        db.exec("DELETE FROM t_outbox");
        db.exec("DELETE FROM t_consumed_message");
        inventoryGateway = new FakeInventoryGateway();
        paidExe = new HandleOrderPaidCmdExe(orderGateway, inventoryGateway, processedMessageGateway, outboxService);
        timeoutExe = new HandleOrderTimeoutCmdExe(orderGateway, inventoryGateway, processedMessageGateway, outboxService,
                org.mockito.Mockito.mock(com.lion.orderplatform.order.domain.gateway.UserCouponGateway.class));
    }

    private static void seedPendingOrder(String orderNo) {
        db.exec("INSERT INTO t_order (id, order_no, user_id, total_amount, status, expire_at, created_at, updated_at) "
                + "VALUES (" + Math.abs(orderNo.hashCode()) + ", '" + orderNo + "', 1001, 599900, 'PENDING_PAYMENT', "
                + "DATEADD('MINUTE', -1, CURRENT_TIMESTAMP), CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    @Test
    @DisplayName("支付成功 vs 超时关单并发（10 轮）：每轮只有一个迁移生效，库存确认/释放只发生一次")
    void paidVsTimeout_onlyOneWins() throws Exception {
        int rounds = 10;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        AtomicInteger paidWins = new AtomicInteger();
        AtomicInteger timeoutWins = new AtomicInteger();
        AtomicInteger both = new AtomicInteger();
        AtomicInteger neither = new AtomicInteger();

        for (int i = 0; i < rounds; i++) {
            final int r = i;
            final String orderNo = "O-RACE-" + r;
            final String payNo = "P-RACE-" + r;
            seedPendingOrder(orderNo);

            CountDownLatch start = new CountDownLatch(1);
            CountDownLatch done = new CountDownLatch(2);
            final int inventoryBefore = inventoryGateway.confirmCalls() + inventoryGateway.releaseCalls();
            pool.submit(() -> {
                try {
                    start.await();
                    db.inTx(() -> paidExe.execute(new OrderPaidMessage("M-PAID-" + r, orderNo, payNo, 599900L)));
                } catch (Exception ignored) {
                    // 竞态中允许出现锁冲突异常；最终一致性由状态与流水断言
                } finally {
                    done.countDown();
                }
            });
            pool.submit(() -> {
                try {
                    start.await();
                    db.inTx(() -> timeoutExe.execute(orderNo));
                } catch (Exception ignored) {
                } finally {
                    done.countDown();
                }
            });
            start.countDown();
            assertTrue(done.await(30, TimeUnit.SECONDS), "round " + r + " did not finish in time");

            String status = String.valueOf(db.query("SELECT status FROM t_order WHERE order_no = '" + orderNo + "'")
                    .get(0).get("status"));
            boolean isPaid = "PAID".equals(status);
            boolean isCancelled = "CANCELLED".equals(status);
            if (isPaid && isCancelled) {
                both.incrementAndGet();
            } else if (isPaid) {
                paidWins.incrementAndGet();
            } else if (isCancelled) {
                timeoutWins.incrementAndGet();
            } else {
                neither.incrementAndGet();
            }
            // 状态流水：每轮恰有 1 条迁移（PAYMENT 或 TIMEOUT），不会两条都写
            int transitionLogs = db.count("SELECT COUNT(*) FROM t_order_status_log WHERE order_no = '" + orderNo + "'");
            assertEquals(1, transitionLogs, "round " + r + " should have exactly one transition log");
            // 库存动作：确认 + 释放 合计恰为 1
            assertEquals(1, inventoryGateway.confirmCalls() + inventoryGateway.releaseCalls() - inventoryBefore,
                    "round " + r + " should confirm or release stock exactly once");
        }
        pool.shutdownNow();

        assertEquals(0, both.get());
        assertEquals(0, neither.get());
        assertEquals(rounds, paidWins.get() + timeoutWins.get());
        // 全部轮次结束后，结果应全部落入合法终态
        assertEquals(0, db.count("SELECT COUNT(*) FROM t_order WHERE status NOT IN ('PAID','CANCELLED')"));
        // Outbox：每单恰有 1 条事件（PAID_CONFIRMED 或 CANCELLED）
        int outboxRows = db.count("SELECT COUNT(*) FROM t_outbox WHERE topic IN ('" + Topics.ORDER_PAID_CONFIRMED
                + "', '" + Topics.ORDER_CANCELLED + "')");
        assertEquals(rounds, outboxRows);
    }
}
