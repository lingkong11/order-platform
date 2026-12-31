package com.lion.orderplatform.order.adapter.controller;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.order.adapter.ratelimit.CreateOrderRateLimiter;
import com.lion.orderplatform.order.app.OrderServiceI;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderControllerTest {

    @Mock
    private OrderServiceI orderService;
    @Mock
    private CreateOrderRateLimiter rateLimiter;

    private SimpleMeterRegistry registry;
    private OrderController controller;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        controller = new OrderController(orderService, rateLimiter, registry);
        lenient().when(rateLimiter.tryAcquire()).thenReturn(true);
    }

    private static CreateOrderCmd cmd() {
        CreateOrderCmd cmd = new CreateOrderCmd();
        cmd.setUserId(1001L);
        cmd.setItems(List.of(new CreateOrderCmd.OrderItemCmd(1L, "iPhone", 599900L, 1)));
        return cmd;
    }

    private static OrderDTO dto(String orderNo) {
        LocalDateTime now = LocalDateTime.now();
        return new OrderDTO(1L, orderNo, 1001L, 549900L, 599900L, 50000L, null, "PENDING_PAYMENT",
                now.plusMinutes(30), now, List.of());
    }

    @Test
    @DisplayName("下单成功：order.create{result=created} 计数 +1，延迟 Timer 记录 1 次")
    void create_recordsMetrics() {
        when(orderService.createOrder(any())).thenReturn(dto("O1"));

        Result<OrderDTO> result = controller.create("k1", cmd());

        assertNotNull(result);
        assertEquals(1.0, registry.get("order.create").tag("result", "created").counter().count());
        assertEquals(1L, registry.get("order.create.latency").tag("result", "created").timer().count());
    }

    @Test
    @DisplayName("被限流：抛 B_RATE_LIMITED，不调用下单服务，计 rate_limited 不计 created")
    void create_rateLimited() {
        when(rateLimiter.tryAcquire()).thenReturn(false);

        BizException ex = assertThrows(BizException.class, () -> controller.create("k1", cmd()));

        assertEquals(ErrorCode.B_RATE_LIMITED.getCode(), ex.getCode());
        verify(orderService, never()).createOrder(any());
        // 没有 created 计数（meter 根本未注册，registry.get 会抛 MeterNotFound，所以用 find 判空）
        assertNull(registry.find("order.create").tag("result", "created").counter());
        assertEquals(1.0, registry.get("order.create").tag("result", "rate_limited").counter().count());
    }

    @Test
    @DisplayName("幂等重放（DuplicateKeyException 后重查命中）：order.create{result=idempotent_replay} +1")
    void create_idempotentReplayRecorded() {
        when(orderService.createOrder(any())).thenThrow(new org.springframework.dao.DuplicateKeyException("dup"));
        when(orderService.findByIdempotentKey("k1")).thenReturn(dto("O1"));

        Result<OrderDTO> result = controller.create("k1", cmd());

        assertNotNull(result);
        assertEquals(1.0, registry.get("order.create").tag("result", "idempotent_replay").counter().count());
    }

    @Test
    @DisplayName("取消订单：order.cancel 计数 +1")
    void cancel_recordsMetric() {
        when(orderService.cancel("O1")).thenReturn(dto("O1"));

        controller.cancel("O1");

        assertEquals(1.0, registry.get("order.cancel").counter().count());
    }
}