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
import com.lion.orderplatform.payment.infrastructure.security.HmacCallbackSigner;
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

    private static final String SECRET = "unit-test-secret";

    @Mock
    private PaymentGateway paymentGateway;
    @Mock
    private OutboxService outboxService;

    private HmacCallbackSigner signer;
    private PaymentCallbackCmdExe exe;

    @BeforeEach
    void setUp() {
        signer = new HmacCallbackSigner(SECRET, 300);
        exe = new PaymentCallbackCmdExe(paymentGateway, outboxService, signer);
    }

    private static Payment payment(String payNo, PaymentStatus status, long amount) {
        return new Payment(1L, payNo, "O1", amount, status, LocalDateTime.now());
    }

    private PaymentCallbackCmd signedCmd(String payNo, boolean success, long amount) {
        long ts = System.currentTimeMillis() / 1000L;
        return new PaymentCallbackCmd(payNo, success, amount, ts, signer.sign(payNo, amount, success, ts));
    }

    @Test
    @DisplayName("callback: 签名合法 + 金额一致 + 成功 -> SUCCESS 并发布 ORDER_PAID")
    void callback_success_publishesOrderPaidEvent() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.INIT, 1000L));
        when(paymentGateway.updateStatus("P1", PaymentStatus.INIT, PaymentStatus.SUCCESS)).thenReturn(true);

        PaymentDTO dto = exe.execute(signedCmd("P1", true, 1000L));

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
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.SUCCESS, 1000L));

        PaymentDTO dto = exe.execute(signedCmd("P1", true, 1000L));

        assertEquals(PaymentStatus.SUCCESS.name(), dto.status());
        verify(paymentGateway, never()).updateStatus(anyString(), any(), any());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("callback: 失败 -> FAILED，不发 ORDER_PAID")
    void callback_failed_noEvent() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.INIT, 1000L));
        when(paymentGateway.updateStatus("P1", PaymentStatus.INIT, PaymentStatus.FAILED)).thenReturn(true);

        PaymentDTO dto = exe.execute(signedCmd("P1", false, 1000L));

        assertEquals(PaymentStatus.FAILED.name(), dto.status());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("callback: 支付单不存在 -> B_PAYMENT_NOT_FOUND")
    void callback_paymentNotFound() {
        when(paymentGateway.findByPayNo("P404")).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> exe.execute(signedCmd("P404", true, 1000L)));
        assertEquals(ErrorCode.B_PAYMENT_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("callback: 并发更新落空（另一回调已处理）-> 不重复发布事件，返回原状态")
    void callback_concurrentUpdateLost() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.INIT, 1000L));
        when(paymentGateway.updateStatus("P1", PaymentStatus.INIT, PaymentStatus.SUCCESS)).thenReturn(false);

        PaymentDTO dto = exe.execute(signedCmd("P1", true, 1000L));

        assertEquals(PaymentStatus.INIT.name(), dto.status());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("callback: 签名错误 -> B_SIGNATURE_INVALID，不读支付单不迁移")
    void callback_badSignatureRejected() {
        long ts = System.currentTimeMillis() / 1000L;
        String badSign = signer.sign("P1", 999L, true, ts); // 用错误金额签名

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new PaymentCallbackCmd("P1", true, 1000L, ts, badSign)));

        assertEquals(ErrorCode.B_SIGNATURE_INVALID.getCode(), ex.getCode());
        verify(paymentGateway, never()).findByPayNo(anyString());
    }

    @Test
    @DisplayName("callback: 时间戳超出时间窗 -> B_CALLBACK_EXPIRED")
    void callback_expiredRejected() {
        long oldTs = System.currentTimeMillis() / 1000L - 600;
        String sign = signer.sign("P1", 1000L, true, oldTs);

        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new PaymentCallbackCmd("P1", true, 1000L, oldTs, sign)));

        assertEquals(ErrorCode.B_CALLBACK_EXPIRED.getCode(), ex.getCode());
        verify(paymentGateway, never()).findByPayNo(anyString());
    }

    @Test
    @DisplayName("callback: 签名合法但金额与支付单不一致 -> B_PAYMENT_AMOUNT_MISMATCH")
    void callback_amountMismatchRejected() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1", PaymentStatus.INIT, 1000L));

        BizException ex = assertThrows(BizException.class, () -> exe.execute(signedCmd("P1", true, 1L)));

        assertEquals(ErrorCode.B_PAYMENT_AMOUNT_MISMATCH.getCode(), ex.getCode());
        verify(paymentGateway, never()).updateStatus(anyString(), any(), any());
    }

    @Test
    @DisplayName("callback: 缺少签名/金额 -> B_BAD_REQUEST")
    void callback_missingFieldsRejected() {
        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new PaymentCallbackCmd("P1", true, null, 1L, "sign")));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }
}
