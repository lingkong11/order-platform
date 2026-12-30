package com.lion.orderplatform.payment.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.payment.app.dto.CreatePaymentCmd;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CreatePaymentCmdExeTest {

    @Mock
    private PaymentGateway paymentGateway;

    private CreatePaymentCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new CreatePaymentCmdExe(paymentGateway);
    }

    @Test
    @DisplayName("createPayment: 生成 P 前缀支付单号，状态 INIT")
    void createPayment_generatesPayNo() {
        PaymentDTO dto = exe.execute(new CreatePaymentCmd("O1", 1000L));

        assertTrue(dto.payNo().startsWith("P"));
        assertEquals(PaymentStatus.INIT.name(), dto.status());
        assertEquals("O1", dto.orderNo());
        assertEquals(1000L, dto.amount());
        verify(paymentGateway).save(any(Payment.class));
    }

    @Test
    @DisplayName("createPayment: 缺少 orderNo -> B_BAD_REQUEST")
    void createPayment_missingOrderNo() {
        BizException ex = assertThrows(BizException.class, () -> exe.execute(new CreatePaymentCmd(null, 100L)));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("createPayment: 金额为负 -> B_BAD_REQUEST")
    void createPayment_negativeAmount() {
        BizException ex = assertThrows(BizException.class, () -> exe.execute(new CreatePaymentCmd("O1", -1L)));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }
}
