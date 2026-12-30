package com.lion.orderplatform.payment.concurrency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxMapper;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.payment.app.dto.RefundDTO;
import com.lion.orderplatform.payment.app.dto.RefundPaymentCmd;
import com.lion.orderplatform.payment.app.executor.command.RefundPaymentCmdExe;
import com.lion.orderplatform.payment.domain.payment.Refund;
import com.lion.orderplatform.payment.infrastructure.persistence.PaymentGatewayImpl;
import com.lion.orderplatform.payment.infrastructure.persistence.PaymentMapper;
import com.lion.orderplatform.payment.infrastructure.persistence.RefundGatewayImpl;
import com.lion.orderplatform.payment.infrastructure.persistence.RefundMapper;
import com.lion.orderplatform.payment.testsupport.H2Db;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 并发退款（H2 真实 SQL + 条件更新）：额度占用 / 幂等键唯一约束的并发仲裁。
 */
class RefundConcurrencyTest {

    private static H2Db db;
    private static PaymentGatewayImpl paymentGateway;
    private static RefundGatewayImpl refundGateway;
    private static RefundPaymentCmdExe exe;

    @BeforeAll
    static void initDb() {
        db = H2Db.start("payment_refund_concurrency")
                .registerMappers(PaymentMapper.class, RefundMapper.class, OutboxMapper.class)
                .runScript("h2/schema.sql");
        paymentGateway = new PaymentGatewayImpl(db.mapper(PaymentMapper.class));
        refundGateway = new RefundGatewayImpl(db.mapper(RefundMapper.class));
        exe = new RefundPaymentCmdExe(paymentGateway, refundGateway,
                new OutboxService(db.mapper(OutboxMapper.class), new ObjectMapper()));
    }

    @AfterAll
    static void closeDb() {
        db.close();
    }

    @BeforeEach
    void resetData() {
        db.exec("DELETE FROM t_refund");
        db.exec("DELETE FROM t_outbox");
        db.exec("DELETE FROM t_payment");
        db.exec("INSERT INTO t_payment (id, pay_no, order_no, amount, status, refunded_amount, created_at, updated_at) "
                + "VALUES (1, 'P1', 'O1', 1000, 'SUCCESS', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
    }

    @Test
    @DisplayName("并发部分退款不超退：实付 1000，20 线程各退 100（不同幂等键）-> 恰 10 次成功，累计 1000")
    void concurrentPartialRefund_cappedAtPaidAmount() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger exceeded = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            String idemKey = "REFUND-" + i;
            pool.submit(() -> {
                try {
                    start.await();
                    db.inTx(() -> exe.execute(new RefundPaymentCmd("P1", 100L, "partial", idemKey)));
                    success.incrementAndGet();
                } catch (BizException e) {
                    if (ErrorCode.B_REFUND_AMOUNT_EXCEEDED.getCode().equals(e.getCode())) {
                        exceeded.incrementAndGet();
                    } else {
                        throw e;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS), "concurrent refunds did not finish in time");
        pool.shutdownNow();

        assertEquals(10, success.get(), "exactly 10 refunds of 100 out of 1000 should succeed");
        assertEquals(10, exceeded.get(), "the rest must be rejected as exceeding refundable amount");
        assertEquals(1000, db.count("SELECT refunded_amount FROM t_payment WHERE pay_no = 'P1'"));
        assertEquals(10, db.count("SELECT COUNT(*) FROM t_refund WHERE pay_no = 'P1' AND status = 'SUCCESS'"));
        assertEquals(10, db.count("SELECT COUNT(*) FROM t_outbox WHERE topic = '" + Topics.ORDER_REFUNDED + "'"));
    }

    @Test
    @DisplayName("同一幂等键并发：16 线程同 payNo + 同 Idempotency-Key -> 只创建 1 笔退款单、额度只占 1 次")
    void concurrentSameIdemKey_onlyOneRefund() throws Exception {
        int threads = 16;
        String idemKey = "IDEM-REFUND-1";
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        Set<String> refundNos = ConcurrentHashMap.newKeySet();
        AtomicInteger duplicates = new AtomicInteger();
        AtomicInteger unexpected = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    RefundDTO dto = db.inTx(() -> exe.execute(new RefundPaymentCmd("P1", 300L, "dup", idemKey)));
                    refundNos.add(dto.refundNo());
                } catch (DuplicateKeyException e) {
                    // 与 PaymentController 一致：唯一键冲突后按 (payNo, idemKey) 重查返回首笔退款单
                    duplicates.incrementAndGet();
                    Refund existing = db.inTx(() -> refundGateway.findByPayNoAndIdemKey("P1", idemKey));
                    if (existing != null) {
                        refundNos.add(existing.refundNo());
                    }
                } catch (Exception e) {
                    unexpected.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertEquals(0, unexpected.get(), "only DuplicateKeyException is expected for losers");
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_refund WHERE pay_no = 'P1'"));
        assertEquals(300, db.count("SELECT refunded_amount FROM t_payment WHERE pay_no = 'P1'"));
        assertEquals(1, db.count("SELECT COUNT(*) FROM t_outbox WHERE topic = '" + Topics.ORDER_REFUNDED + "'"));
        assertEquals(1, refundNos.size(), "all responses must return the same refundNo");
        assertTrue(duplicates.get() >= 1);
    }
}
