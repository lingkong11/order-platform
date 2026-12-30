package com.lion.orderplatform.payment.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.payment.app.dto.PaymentDTO;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentQryExeTest {

    @Mock
    private PaymentGateway paymentGateway;

    private GetPaymentQryExe getQryExe;
    private ListPaymentsByOrderQryExe listQryExe;

    @BeforeEach
    void setUp() {
        getQryExe = new GetPaymentQryExe(paymentGateway);
        listQryExe = new ListPaymentsByOrderQryExe(paymentGateway);
    }

    private static Payment payment(String payNo) {
        return new Payment(1L, payNo, "O1", 1000L, PaymentStatus.SUCCESS, LocalDateTime.now());
    }

    @Test
    @DisplayName("getByPayNo: 存在 -> 返回 DTO；不存在 -> B_PAYMENT_NOT_FOUND")
    void get_mapsAndNotFound() {
        when(paymentGateway.findByPayNo("P1")).thenReturn(payment("P1"));
        when(paymentGateway.findByPayNo("P404")).thenReturn(null);

        PaymentDTO dto = getQryExe.execute("P1");
        assertEquals("P1", dto.payNo());
        assertEquals("SUCCESS", dto.status());
        assertEquals(1000L, dto.amount());

        BizException ex = assertThrows(BizException.class, () -> getQryExe.execute("P404"));
        assertEquals(ErrorCode.B_PAYMENT_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("listByOrderNo: 返回该订单的支付单列表")
    void list_returnsPayments() {
        when(paymentGateway.findByOrderNo("O1")).thenReturn(List.of(payment("P1"), payment("P2")));

        List<PaymentDTO> list = listQryExe.execute("O1");

        assertEquals(2, list.size());
        assertEquals("P1", list.get(0).payNo());
    }

    @Test
    @DisplayName("listByOrderNo: 缺少 orderNo -> B_BAD_REQUEST")
    void list_blankOrderNo() {
        BizException ex = assertThrows(BizException.class, () -> listQryExe.execute(" "));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }
}
