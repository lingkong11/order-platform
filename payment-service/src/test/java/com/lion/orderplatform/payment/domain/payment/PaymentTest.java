package com.lion.orderplatform.payment.domain.payment;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.PaymentStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaymentTest {

    private static Payment newPayment() {
        return Payment.create(1L, "P1", "O1", 1000L, LocalDateTime.now());
    }

    @Test
    @DisplayName("create: 初始状态 INIT")
    void create_isInit() {
        Payment payment = newPayment();
        assertEquals(PaymentStatus.INIT, payment.status());
        assertTrue(payment.isInit());
    }

    @Test
    @DisplayName("markSuccess: INIT -> SUCCESS")
    void markSuccess() {
        Payment payment = newPayment();
        payment.markSuccess();
        assertEquals(PaymentStatus.SUCCESS, payment.status());
    }

    @Test
    @DisplayName("markFailed: INIT -> FAILED")
    void markFailed() {
        Payment payment = newPayment();
        payment.markFailed();
        assertEquals(PaymentStatus.FAILED, payment.status());
    }

    @Test
    @DisplayName("终态不可再迁移：SUCCESS 不能再次 markSuccess / markFailed")
    void terminalStateRejectsTransition() {
        Payment payment = newPayment();
        payment.markSuccess();

        BizException ex1 = assertThrows(BizException.class, payment::markSuccess);
        BizException ex2 = assertThrows(BizException.class, payment::markFailed);

        assertEquals(ErrorCode.B_PAYMENT_STATUS_INVALID.getCode(), ex1.getCode());
        assertEquals(ErrorCode.B_PAYMENT_STATUS_INVALID.getCode(), ex2.getCode());
        assertEquals(PaymentStatus.SUCCESS, payment.status());
    }
}
