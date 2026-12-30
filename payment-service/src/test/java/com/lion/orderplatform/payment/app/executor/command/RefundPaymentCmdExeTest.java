package com.lion.orderplatform.payment.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderRefundedEvent;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.payment.app.dto.RefundDTO;
import com.lion.orderplatform.payment.app.dto.RefundPaymentCmd;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.gateway.RefundGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import com.lion.orderplatform.payment.domain.payment.Refund;
import com.lion.orderplatform.payment.domain.payment.RefundStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefundPaymentCmdExeTest {

    @Mock
    private PaymentGateway paymentGateway;
    @Mock
    private RefundGateway refundGateway;
    @Mock
    private OutboxService outboxService;

    private RefundPaymentCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new RefundPaymentCmdExe(paymentGateway, refundGateway, outboxService);
    }

    private static Payment payment(PaymentStatus status, long amount, long refunded) {
        return new Payment(1L, "P1", "O1", amount, status, LocalDateTime.now(), refunded);
    }

    @Test
    @DisplayName("refund: 全额退款 -> 退款单 SUCCESS，发布 ORDER_REFUNDED（amount=全额）")
    void refund_full() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment(PaymentStatus.SUCCESS, 1000L, 0L));
        when(paymentGateway.reserveRefund("P1", 1000L)).thenReturn(true);

        RefundDTO dto = exe.execute(new RefundPaymentCmd("P1", 1000L, "不想要了", "K1"));

        assertEquals("SUCCESS", dto.status());
        assertEquals(1000L, dto.amount());
        assertTrue(dto.refundNo().startsWith("R"));
        verify(refundGateway).save(any(Refund.class));
        ArgumentCaptor<OrderRefundedEvent> captor = ArgumentCaptor.forClass(OrderRefundedEvent.class);
        verify(outboxService).enqueue(eq(Topics.ORDER_REFUNDED), captor.capture());
        assertEquals("O1", captor.getValue().orderNo());
        assertEquals(1000L, captor.getValue().amount());
    }

    @Test
    @DisplayName("refund: 部分退款 -> 成功（累计由 DB 条件更新保证不超退）")
    void refund_partial() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment(PaymentStatus.SUCCESS, 1000L, 500L));
        when(paymentGateway.reserveRefund("P1", 300L)).thenReturn(true);

        RefundDTO dto = exe.execute(new RefundPaymentCmd("P1", 300L, "部分退款", "K2"));

        assertEquals("SUCCESS", dto.status());
        assertEquals(300L, dto.amount());
    }

    @Test
    @DisplayName("refund: 超过可退金额 -> B_REFUND_AMOUNT_EXCEEDED，不占额度不落单")
    void refund_exceedsRefundable() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment(PaymentStatus.SUCCESS, 1000L, 800L));

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new RefundPaymentCmd("P1", 300L, null, "K3")));

        assertEquals(ErrorCode.B_REFUND_AMOUNT_EXCEEDED.getCode(), ex.getCode());
        verify(paymentGateway, never()).reserveRefund(anyString(), anyLong());
        verify(refundGateway, never()).save(any());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("refund: 支付单非 SUCCESS -> B_PAYMENT_STATUS_INVALID")
    void refund_notPaid() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment(PaymentStatus.INIT, 1000L, 0L));

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new RefundPaymentCmd("P1", 100L, null, null)));

        assertEquals(ErrorCode.B_PAYMENT_STATUS_INVALID.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("refund: 支付单不存在 -> B_PAYMENT_NOT_FOUND")
    void refund_paymentNotFound() {
        when(paymentGateway.findByPayNo("P404")).thenReturn(null);

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new RefundPaymentCmd("P404", 100L, null, null)));

        assertEquals(ErrorCode.B_PAYMENT_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("refund: 幂等键命中 -> 直接返回已存在退款单，不占额度、不重复发事件")
    void refund_idempotentKeyHit() {
        Refund existing = new Refund(9L, "R9", "P1", "O1", 300L, "r", "K1", RefundStatus.SUCCESS, LocalDateTime.now());
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment(PaymentStatus.SUCCESS, 1000L, 300L));
        when(refundGateway.findByPayNoAndIdemKey("P1", "K1")).thenReturn(existing);

        RefundDTO dto = exe.execute(new RefundPaymentCmd("P1", 300L, "r", "K1"));

        assertEquals("R9", dto.refundNo());
        verify(paymentGateway, never()).reserveRefund(anyString(), anyLong());
        verify(refundGateway, never()).save(any());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("refund: 并发占用额度落空（CAS 失败）-> B_REFUND_AMOUNT_EXCEEDED")
    void refund_reserveCasLost() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment(PaymentStatus.SUCCESS, 1000L, 0L));
        when(paymentGateway.reserveRefund("P1", 600L)).thenReturn(false);

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new RefundPaymentCmd("P1", 600L, null, "K4")));

        assertEquals(ErrorCode.B_REFUND_AMOUNT_EXCEEDED.getCode(), ex.getCode());
        verify(refundGateway, never()).save(any());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("refund: 参数非法（金额 <= 0）-> B_BAD_REQUEST")
    void refund_invalidArgs() {
        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new RefundPaymentCmd("P1", 0L, null, null)));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }
}
