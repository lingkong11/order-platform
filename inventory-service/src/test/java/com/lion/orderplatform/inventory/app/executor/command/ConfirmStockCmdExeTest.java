package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.inventory.domain.gateway.StockReservationGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ConfirmStockCmdExeTest {

    @Mock
    private StockReservationGateway reservationGateway;

    private ConfirmStockCmdExe exe;

    @BeforeEach
    void setUp() {
        exe = new ConfirmStockCmdExe(reservationGateway);
    }

    @Test
    @DisplayName("confirm: RESERVED -> CONFIRMED")
    void confirm_success() {
        when(reservationGateway.confirmReserved("O1")).thenReturn(1);

        exe.execute("O1");

        verify(reservationGateway).confirmReserved("O1");
        verify(reservationGateway, never()).countByOrderNo("O1");
    }

    @Test
    @DisplayName("confirm: 已确认过 -> 幂等（不抛异常）")
    void confirm_alreadyConfirmedIsIdempotent() {
        when(reservationGateway.confirmReserved("O1")).thenReturn(0);
        when(reservationGateway.countByOrderNo("O1")).thenReturn(1L);

        exe.execute("O1");

        verify(reservationGateway).countByOrderNo("O1");
    }

    @Test
    @DisplayName("confirm: 无预扣记录 -> B_RESERVATION_NOT_FOUND")
    void confirm_noReservationThrows() {
        when(reservationGateway.confirmReserved("O404")).thenReturn(0);
        when(reservationGateway.countByOrderNo("O404")).thenReturn(0L);

        BizException ex = assertThrows(BizException.class, () -> exe.execute("O404"));

        assertEquals(ErrorCode.B_RESERVATION_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("confirm: 空订单号 -> B_BAD_REQUEST")
    void confirm_blankOrderNo() {
        BizException ex = assertThrows(BizException.class, () -> exe.execute(" "));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }
}
