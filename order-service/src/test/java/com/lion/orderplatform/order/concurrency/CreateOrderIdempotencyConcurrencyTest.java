package com.lion.orderplatform.order.concurrency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.app.executor.command.CreateOrderCmdExe;
import com.lion.orderplatform.order.app.executor.query.FindOrderByIdempotencyKeyQryExe;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 并发幂等下单（H2 真实 SQL + 唯一约束 + 事务回滚）：
 * 32 个线程携带同一个 Idempotency-Key 同时下单，裁决依赖 t_idempotent 主键唯一约束。
 */
class CreateOrderIdempotencyConcurrencyTest {

    private static H2Db db;
    private static OrderGatewayImpl orderGateway;
    private static IdempotencyGatewayImpl idempotencyGateway;
    private static OutboxService outboxService;

    private FakeInventoryGateway inventoryGateway;
    private CreateOrderCmdExe exe;
    private FindOrderByIdempotencyKeyQryExe findByIdempotencyKeyQryExe;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("order_idempotency_concurrency")
                .registerMappers(OrderMapper.class, OrderItemMapper.class, OrderStatusLogMapper.class,
                        IdempotentMapper.class, OutboxMapper.class, UserCouponMapper.class)
                .runScript("h2/schema.sql");
        OrderStatusLogGatewayImpl logGateway = new OrderStatusLogGatewayImpl(db.mapper(OrderStatusLogMapper.class));
        orderGateway = new OrderGatewayImpl(db.mapper(OrderMapper.class), db.mapper(OrderItemMapper.class), logGateway);
        idempotencyGateway = new IdempotencyGatewayImpl(db.mapper(IdempotentMapper.class));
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
        db.exec("DELETE FROM t_idempotent");
        db.exec("DELETE FROM t_outbox");
        inventoryGateway = new FakeInventoryGateway();
        exe = new CreateOrderCmdExe(orderGateway, idempotencyGateway, inventoryGateway, outboxService,
                mock(RocketMQTemplate.class), new OrderProperties(),
                new UserCouponGatewayImpl(db.mapper(UserCouponMapper.class)));
        findByIdempotencyKeyQryExe = new FindOrderByIdempotencyKeyQryExe(idempotencyGateway, orderGateway);
    }

    private static CreateOrderCmd cmd(String key) {
        CreateOrderCmd cmd = new CreateOrderCmd();
        cmd.setUserId(1001L);
        cmd.setItems(List.of(new CreateOrderCmd.OrderItemCmd(1L, "iPhone 16", 599900L, 1)));
        cmd.setIdempotencyKey(key);
        return cmd;
    }

    @Test
    @DisplayName("同 Idempotency-Key 32 线程并发 -> 只创建 1 单；失败者均为幂等冲突；库存净占用 1")
    void concurrentCreate_sameKey_createsSingleOrder() throws Exception {
        int threads = 32;
        String key = "IDEM-CONCURRENT-1";
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        Set<String> returnedOrderNos = ConcurrentHashMap.newKeySet();
        AtomicInteger conflicts = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    OrderDTO dto = db.inTx(() -> exe.execute(cmd(key)));
                    returnedOrderNos.add(dto.orderNo());
                } catch (DuplicateKeyException e) {
                    // 与 OrderController 一致：唯一键冲突后按 key 重查，返回首个已提交的订单
                    conflicts.incrementAndGet();
                    OrderDTO existing = db.inTx(() -> findByIdempotencyKeyQryExe.execute(key));
                    if (existing != null) {
                        returnedOrderNos.add(existing.orderNo());
                    }
                } catch (BizException e) {
                    if (ErrorCode.B_IDEMPOTENT_CONFLICT.getCode().equals(e.getCode())) {
                        conflicts.incrementAndGet();
                    } else {
                        unexpected.incrementAndGet();
                    }
                } catch (Exception e) {
                    unexpected.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS), "concurrent creates did not finish in time");
        pool.shutdownNow();

        assertEquals(0, unexpected.get(), "only B_IDEMPOTENT_CONFLICT is expected for losers");
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_order"));
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_idempotent WHERE idem_key = '" + key + "'"));
        assertEquals(1, returnedOrderNos.size(), "all successful responses must return the same orderNo");
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_order_status_log WHERE reason = 'CREATE'"));
        assertEquals(1, inventoryGateway.activeReservations(), "losers must compensate their reservation");
        assertTrue(conflicts.get() >= 1, "at least one request should lose the idempotency race");
    }

    @Test
    @DisplayName("不同 Idempotency-Key 并发 -> 各自创建独立订单")
    void concurrentCreate_distinctKeys_createDistinctOrders() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        Set<String> orderNos = ConcurrentHashMap.newKeySet();

        for (int i = 0; i < threads; i++) {
            String key = "IDEM-DISTINCT-" + i;
            pool.submit(() -> {
                try {
                    start.await();
                    OrderDTO dto = db.inTx(() -> exe.execute(cmd(key)));
                    orderNos.add(dto.orderNo());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertEquals(threads, db.count("SELECT COUNT(*) FROM t_order"));
        assertEquals(threads, orderNos.size());
        assertEquals(threads, inventoryGateway.activeReservations());
    }
}
