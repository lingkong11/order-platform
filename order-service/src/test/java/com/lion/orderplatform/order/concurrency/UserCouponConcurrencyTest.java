package com.lion.orderplatform.order.concurrency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.app.dto.CancelOrderCmd;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.app.executor.command.CancelOrderCmdExe;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * 优惠券核销并发（H2 真实 SQL + 条件更新）：同一张券并发下单只成功一单；取消订单退回券。
 */
class UserCouponConcurrencyTest {

    private static final long COUPON_ID = 9001L;
    private static final long USER_ID = 1001L;

    private static H2Db db;
    private static OrderGatewayImpl orderGateway;
    private static IdempotencyGatewayImpl idempotencyGateway;
    private static UserCouponGatewayImpl userCouponGateway;
    private static OutboxService outboxService;

    private FakeInventoryGateway inventoryGateway;
    private CreateOrderCmdExe createExe;
    private CancelOrderCmdExe cancelExe;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("order_coupon_concurrency")
                .registerMappers(OrderMapper.class, OrderItemMapper.class, OrderStatusLogMapper.class,
                        IdempotentMapper.class, OutboxMapper.class, UserCouponMapper.class)
                .runScript("h2/schema.sql");
        OrderStatusLogGatewayImpl logGateway = new OrderStatusLogGatewayImpl(db.mapper(OrderStatusLogMapper.class));
        orderGateway = new OrderGatewayImpl(db.mapper(OrderMapper.class), db.mapper(OrderItemMapper.class), logGateway);
        idempotencyGateway = new IdempotencyGatewayImpl(db.mapper(IdempotentMapper.class));
        userCouponGateway = new UserCouponGatewayImpl(db.mapper(UserCouponMapper.class));
        outboxService = new OutboxService(db.mapper(OutboxMapper.class), new ObjectMapper());
    }

    @AfterAll
    static void closeDb() {
        db.close();
    }

    @BeforeEach
    void resetData() {
        for (String table : List.of("t_order_item", "t_order_status_log", "t_order", "t_idempotent",
                "t_outbox", "t_user_coupon")) {
            db.exec("DELETE FROM " + table);
        }
        db.exec("INSERT INTO t_user_coupon (id, coupon_id, user_id, amount, threshold, status, used_order_no, used_at, "
                + "expire_at, created_at, updated_at) VALUES (" + COUPON_ID + ", 2001, " + USER_ID + ", 20000, 200000, "
                + "'UNUSED', NULL, NULL, DATEADD('DAY', 30, CURRENT_TIMESTAMP), CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
        inventoryGateway = new FakeInventoryGateway();
        createExe = new CreateOrderCmdExe(orderGateway, idempotencyGateway, inventoryGateway, outboxService,
                mock(RocketMQTemplate.class), new OrderProperties(), userCouponGateway);
        cancelExe = new CancelOrderCmdExe(orderGateway, inventoryGateway, outboxService, userCouponGateway);
    }

    private static CreateOrderCmd cmd(String key) {
        CreateOrderCmd cmd = new CreateOrderCmd();
        cmd.setUserId(USER_ID);
        cmd.setItems(List.of(new CreateOrderCmd.OrderItemCmd(1L, "iPhone 16", 599900L, 2)));
        cmd.setIdempotencyKey(key);
        cmd.setUserCouponId(COUPON_ID);
        return cmd;
    }

    @Test
    @DisplayName("同一张券 20 线程并发下单（不同幂等键）-> 恰 1 单成功，券只核销一次")
    void concurrentCreate_sameCoupon_onlyOneOrder() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        Set<String> orderNos = ConcurrentHashMap.newKeySet();
        AtomicInteger couponUsed = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();
        Set<String> errors = ConcurrentHashMap.newKeySet();

        for (int i = 0; i < threads; i++) {
            String key = "COUPON-RACE-" + i;
            pool.submit(() -> {
                try {
                    start.await();
                    OrderDTO dto = db.inTx(() -> createExe.execute(cmd(key)));
                    orderNos.add(dto.orderNo());
                } catch (BizException e) {
                    // 读到已被核销的券 -> B_COUPON_NOT_USABLE；核销 CAS 落空 -> B_COUPON_ALREADY_USED，两者都是合法的拒绝
                    if (ErrorCode.B_COUPON_ALREADY_USED.getCode().equals(e.getCode())
                            || ErrorCode.B_COUPON_NOT_USABLE.getCode().equals(e.getCode())) {
                        couponUsed.incrementAndGet();
                    } else {
                        errors.add("Biz:" + e.getCode() + " " + e.getMessage());
                        unexpected.incrementAndGet();
                    }
                } catch (Exception e) {
                    errors.add(e.getClass().getSimpleName() + ": " + e.getMessage());
                    unexpected.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS), "concurrent coupon creates did not finish in time");
        pool.shutdownNow();

        assertEquals(0, unexpected.get(), "only B_COUPON_ALREADY_USED is expected for losers, got: " + errors);
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_order"));
        assertEquals(1, orderNos.size());
        assertEquals(threads - 1, couponUsed.get(), "all losers must be rejected as coupon already used/unusable");
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_user_coupon WHERE id = " + COUPON_ID + " AND status = 'USED'"));
        String winnerOrderNo = orderNos.iterator().next();
        assertEquals(winnerOrderNo, db.query("SELECT used_order_no FROM t_user_coupon WHERE id = " + COUPON_ID)
                .get(0).get("used_order_no"));
        // 应付金额 = 1199800 - 满减 50000 - 券 20000
        assertEquals(1129800, db.count("SELECT total_amount FROM t_order"));
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_outbox WHERE topic = '" + Topics.ORDER_CREATED + "'"));
        assertEquals(1, inventoryGateway.activeReservations(), "losers must roll back their order (no stock left active)");
    }

    @Test
    @DisplayName("取消订单退券：USED -> UNUSED，used_order_no 清空；重复取消不重复退券")
    void cancelOrder_releasesCoupon() {
        OrderDTO created = db.inTx(() -> createExe.execute(cmd("COUPON-CANCEL-1")));
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_user_coupon WHERE status = 'USED'"));

        db.inTx(() -> cancelExe.execute(new CancelOrderCmd(created.orderNo())));

        assertEquals("UNUSED", db.query("SELECT status FROM t_user_coupon WHERE id = " + COUPON_ID).get(0).get("status"));
        assertNull(db.query("SELECT used_order_no FROM t_user_coupon WHERE id = " + COUPON_ID).get(0).get("used_order_no"));
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_order WHERE status = 'CANCELLED'"));

        // 券已退回，可再次用于新订单
        OrderDTO second = db.inTx(() -> createExe.execute(cmd("COUPON-CANCEL-2")));
        assertTrue(second.orderNo() != null);
        assertEquals(second.orderNo(), db.query("SELECT used_order_no FROM t_user_coupon WHERE id = " + COUPON_ID)
                .get(0).get("used_order_no"));

        // 重复取消（已取消）被状态机拒绝，不影响券
        assertThrows(BizException.class, () -> db.inTx(() -> cancelExe.execute(new CancelOrderCmd(created.orderNo()))));
        assertEquals("USED", db.query("SELECT status FROM t_user_coupon WHERE id = " + COUPON_ID).get(0).get("status"));
    }
}
