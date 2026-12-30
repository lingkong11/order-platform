package com.lion.orderplatform.payment.concurrency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.payment.app.dto.PaymentCallbackCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.app.executor.command.PaymentCallbackCmdExe;
import com.lion.orderplatform.payment.infrastructure.persistence.PaymentGatewayImpl;
import com.lion.orderplatform.payment.infrastructure.security.HmacCallbackSigner;
import com.lion.orderplatform.payment.infrastructure.persistence.PaymentMapper;
import com.lion.orderplatform.payment.testsupport.H2Db;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 并发支付回调（H2 真实 SQL + CAS）：16 个线程同时回调同一支付单，
 * 只有一次 INIT → SUCCESS 迁移成功，只产生 1 条 ORDER_PAID outbox 消息。
 */
class PaymentCallbackConcurrencyTest {

    private static H2Db db;
    private static PaymentGatewayImpl paymentGateway;
    private static OutboxService outboxService;

    private PaymentCallbackCmdExe exe;
    private HmacCallbackSigner signer;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("payment_concurrency")
                .registerMappers(PaymentMapper.class, OutboxMapper.class)
                .runScript("h2/schema.sql");
        paymentGateway = new PaymentGatewayImpl(db.mapper(PaymentMapper.class));
        outboxService = new OutboxService(db.mapper(OutboxMapper.class), new ObjectMapper());
    }

    @AfterAll
    static void closeDb() {
        db.close();
    }

    @BeforeEach
    void resetData() {
        db.exec("DELETE FROM t_outbox");
        db.exec("DELETE FROM t_payment");
        db.exec("INSERT INTO t_payment (id, pay_no, order_no, amount, status, refunded_amount, created_at, updated_at) "
                + "VALUES (1, 'P1', 'O1', 1000, 'INIT', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
        signer = new HmacCallbackSigner("concurrency-test-secret", 300);
        exe = new PaymentCallbackCmdExe(paymentGateway, outboxService, signer);
    }

    @Test
    @DisplayName("并发回调只生效一次：16 线程同 payNo -> 状态 SUCCESS 且只有 1 条 ORDER_PAID 消息")
    void concurrentCallback_onlyOneEffective() throws Exception {
        int threads = 16;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger succeededResponses = new AtomicInteger();
        long ts = System.currentTimeMillis() / 1000L;
        String sign = signer.sign("P1", 1000L, true, ts);

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    PaymentDTO dto = db.inTx(() -> exe.execute(new PaymentCallbackCmd("P1", true, 1000L, ts, sign)));
                    if ("SUCCESS".equals(dto.status())) {
                        succeededResponses.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS), "concurrent callbacks did not finish in time");
        pool.shutdownNow();

        assertEquals(1, db.count("SELECT COUNT(*) FROM t_payment WHERE pay_no = 'P1' AND status = 'SUCCESS'"));
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_outbox WHERE topic = '" + Topics.ORDER_PAID + "'"));
        // 只有一个线程抢到 CAS（其响应为 SUCCESS）；其余要么读到 SUCCESS（幂等返回），要么落空返回 INIT
        assertTrue(succeededResponses.get() >= 1);
        List<Map<String, Object>> outbox = db.query("SELECT payload FROM t_outbox");
        assertTrue(String.valueOf(outbox.get(0).get("payload")).contains("\"payNo\":\"P1\""));
    }
}
