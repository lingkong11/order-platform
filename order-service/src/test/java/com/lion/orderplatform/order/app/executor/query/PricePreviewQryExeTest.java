package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.PricePreviewDTO;
import com.lion.orderplatform.order.app.dto.PricePreviewQry;
import com.lion.orderplatform.order.domain.coupon.CouponStatus;
import com.lion.orderplatform.order.domain.coupon.UserCoupon;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PricePreviewQryExeTest {

    @Mock
    private UserCouponGateway userCouponGateway;

    private PricePreviewQryExe exe;

    @BeforeEach
    void setUp() {
        exe = new PricePreviewQryExe(userCouponGateway);
    }

    private static CreateOrderCmd.OrderItemCmd item(long skuId, long price, int qty) {
        return new CreateOrderCmd.OrderItemCmd(skuId, "SKU-" + skuId, price, qty);
    }

    @Test
    @DisplayName("试算不带券：原价 600000 -> 满减 50000、应付 550000")
    void preview_withoutCoupon() {
        PricePreviewDTO dto = exe.execute(new PricePreviewQry(1001L, List.of(item(1, 600_000, 1)), null));

        assertEquals(600_000, dto.originalAmount());
        assertEquals(50_000, dto.fullReduction());
        assertEquals(0, dto.couponDiscount());
        assertEquals(550_000, dto.payableAmount());
        assertTrue(dto.couponUsable());
        assertEquals(1, dto.lines().size());
        assertEquals(50_000, dto.lines().get(0).discountAmount());
        assertEquals(550_000, dto.lines().get(0).payable());
    }

    @Test
    @DisplayName("试算带可用券：满减 + 券叠加")
    void preview_withUsableCoupon() {
        when(userCouponGateway.find(9001L)).thenReturn(new UserCoupon(9001L, 2001L, 1001L, 20_000, 200_000,
                CouponStatus.UNUSED, null, LocalDateTime.now().plusDays(1)));

        PricePreviewDTO dto = exe.execute(new PricePreviewQry(1001L, List.of(item(1, 600_000, 1)), 9001L));

        assertTrue(dto.couponUsable());
        assertEquals(20_000, dto.couponDiscount());
        assertEquals(70_000, dto.discountAmount());
        assertEquals(530_000, dto.payableAmount());
    }

    @Test
    @DisplayName("试算带不可用券（未达门槛）：按不带券算并标记 couponUsable=false")
    void preview_withUnusableCoupon() {
        when(userCouponGateway.find(9001L)).thenReturn(new UserCoupon(9001L, 2001L, 1001L, 20_000, 200_000,
                CouponStatus.UNUSED, null, LocalDateTime.now().plusDays(1)));

        PricePreviewDTO dto = exe.execute(new PricePreviewQry(1001L, List.of(item(1, 1_000, 1)), 9001L));

        assertFalse(dto.couponUsable());
        assertEquals(0, dto.couponDiscount());
        assertEquals(1_000, dto.payableAmount());
    }

    @Test
    @DisplayName("试算带不存在的券：couponUsable=false，不抛异常")
    void preview_withMissingCoupon() {
        when(userCouponGateway.find(404L)).thenReturn(null);

        PricePreviewDTO dto = exe.execute(new PricePreviewQry(1001L, List.of(item(1, 100_000, 1)), 404L));

        assertFalse(dto.couponUsable());
        assertEquals(5_000, dto.fullReduction());
        assertEquals(95_000, dto.payableAmount());
    }

    @Test
    @DisplayName("试算：明细为空 -> B_BAD_REQUEST")
    void preview_invalidItems() {
        BizException ex = assertThrows(BizException.class,
                () -> exe.execute(new PricePreviewQry(1001L, List.of(), null)));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }
}
