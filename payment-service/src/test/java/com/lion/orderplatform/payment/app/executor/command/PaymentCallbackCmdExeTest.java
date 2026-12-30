package com.lion.orderplatform.payment.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.payment.app.dto.PaymentCallbackCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentCallbackCmdExeTest {

    @Mock
    private PaymentGateway paymentGateway;
    @Mock
    private OutboxService outboxService;

    private PaymentCallbackCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new PaymentCallbackCmdExe(paymentGateway, outboxService);
    }

    private static Payment payment(String payNo, PaymentStatus status) {
        return new Payment(1L, payNo, "O1", 1000L, status, LocalDateTime.now());
    }

    @Test
    @DisplayName("callback: 成功 -> SUCCESS 并通过 outbox 发布 ORDER_PAID 事件")
    void callback_success_publishesOrderPaidEvent() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.INIT));
        when(paymentGateway.updateStatus("P1", PaymentStatus.INIT, PaymentStatus.SUCCESS)).thenReturn(true);

        PaymentDTO dto = exe.execute(new PaymentCallbackCmd("P1", true));

        assertEquals(PaymentStatus.SUCCESS.name(), dto.status());

        ArgumentCaptor<OrderPaidMessage> captor = ArgumentCaptor.forClass(OrderPaidMessage.class);
        verify(outboxService).enqueue(eq(Topics.ORDER_PAID), captor.capture());
        assertEquals("O1", captor.getValue().orderNo());
        assertEquals("P1", captor.getValue().payNo());
        assertEquals(1000L, captor.getValue().amount());
    }

    @Test
    @DisplayName("callback: 重复回调（已 SUCCESS）-> 幂等返回，不重复发消息")
    void callback_idempotentWhenAlreadyProcessed() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.SUCCESS));

        PaymentDTO dto = exe.execute(new PaymentCallbackCmd("P1", true));

        assertEquals(PaymentStatus.SUCCESS.name(), dto.status());
        verify(paymentGateway, never()).updateStatus(anyString(), any(), any());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("callback: 失败 -> FAILED，不发 ORDER_PAID")
    void callback_failed_noEvent() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.INIT));
        when(paymentGateway.updateStatus("P1", PaymentStatus.INIT, PaymentStatus.FAILED)).thenReturn(true);

        PaymentDTO dto = exe.execute(new PaymentCallbackCmd("P1", false));

        assertEquals(PaymentStatus.FAILED.name(), dto.status());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("callback: 支付单不存在 -> B_PAYMENT_NOT_FOUND")
    void callback_paymentNotFound() {
        when(paymentGateway.findByPayNo("P404")).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> exe.execute(new PaymentCallbackCmd("P404", true)));
        assertEquals(ErrorCode.B_PAYMENT_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("callback: 并发更新落空（另一回调已处理）-> 不重复发布事件，返回原状态")
    void callback_concurrentUpdateLost() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.INIT));
        when(paymentGateway.updateStatus("P1", PaymentStatus.INIT, PaymentStatus.SUCCESS)).thenReturn(false);

        PaymentDTO dto = exe.execute(new PaymentCallbackCmd("P1", true));

        assertEquals(PaymentStatus.INIT.name(), dto.status());
        verify(outboxService, never()).enqueue(anyString(), any());
    }
}
