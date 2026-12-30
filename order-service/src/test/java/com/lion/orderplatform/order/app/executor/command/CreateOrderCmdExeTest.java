package com.lion.orderplatform.order.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.OrderCreatedEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.config.OrderProperties;
import com.lion.orderplatform.order.domain.gateway.IdempotencyGateway;
import com.lion.orderplatform.order.domain.gateway.IdempotencyRecord;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import com.lion.orderplatform.order.domain.gateway.UserCouponGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import com.lion.orderplatform.order.domain.order.OrderItem;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreateOrderCmdExeTest {

    @Mock
    private OrderGateway orderGateway;
    @Mock
    private UserCouponGateway userCouponGateway;
    @Mock
    private IdempotencyGateway idempotencyGateway;
    @Mock
    private InventoryGateway inventoryGateway;
    @Mock
    private OutboxService outboxService;
    @Mock
    private RocketMQTemplate rocketMQTemplate;

    private CreateOrderCmdExe exe;

    @BeforeEach
    void setUp() {
        OrderProperties properties = new OrderProperties();
        properties.setExpireMinutes(30);
        exe = new CreateOrderCmdExe(orderGateway, idempotencyGateway, inventoryGateway,
                outboxService, rocketMQTemplate, properties, userCouponGateway);
    }

    private static CreateOrderCmd cmd(String key) {
        CreateOrderCmd cmd = new CreateOrderCmd();
        cmd.setUserId(1001L);
        cmd.setItems(List.of(new CreateOrderCmd.OrderItemCmd(1L, "iPhone 16", 599900L, 2)));
        cmd.setIdempotencyKey(key);
        return cmd;
    }

    private static Order existingOrder(String orderNo, OrderStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return new Order(1L, orderNo, 1001L, Money.of(1199800L), status, now.plusMinutes(30), now,
                List.of(new OrderItem(1L, "iPhone 16", Money.of(599900L), 2)));
    }

    @Test
    @DisplayName("成功路径 -> 保存订单、预扣库存、CAS 推进状态、写 outbox、记录幂等")
    void create_happyPath() {
        when(idempotencyGateway.find("key-1")).thenReturn(null);
        when(orderGateway.updateStatus(anyString(), eq(OrderStatus.CREATED), eq(OrderStatus.PENDING_PAYMENT), eq(StatusChangeReason.CREATE)))
                .thenReturn(true);
        when(outboxService.enqueue(anyString(), any())).thenReturn("mid");

        OrderDTO dto = exe.execute(cmd("key-1"));

        assertEquals(OrderStatus.PENDING_PAYMENT.name(), dto.status());
        // 原价 1199800 满足满减最高档（≥500000 减 50000）-> 应付 1149800（无券）
        assertEquals(1199800L, dto.originalAmount());
        assertEquals(50000L, dto.discountAmount());
        assertEquals(1149800L, dto.totalAmount());
        assertTrue(dto.orderNo().startsWith("O"));

        verify(orderGateway).save(any(Order.class));
        verify(inventoryGateway).reserve(eq(dto.orderNo()), any());
        verify(orderGateway).updateStatus(dto.orderNo(), OrderStatus.CREATED, OrderStatus.PENDING_PAYMENT, StatusChangeReason.CREATE);
        verify(outboxService).enqueue(eq(Topics.ORDER_CREATED), any(OrderCreatedEvent.class));
        verify(idempotencyGateway).record("key-1", dto.orderNo());
        verify(rocketMQTemplate).syncSendDelayTimeSeconds(eq(Topics.ORDER_TIMEOUT_CHECK), eq(dto.orderNo()), eq(1800L));
    }

    @Test
    @DisplayName("相同幂等 key 返回已有订单，不重复创建")
    void create_replaysExistingOrder() {
        when(idempotencyGateway.find("key-1")).thenReturn(new IdempotencyRecord("key-1", "O-EXISTING"));
        when(orderGateway.findByOrderNo("O-EXISTING"))
                .thenReturn(existingOrder("O-EXISTING", OrderStatus.PENDING_PAYMENT));

        OrderDTO dto = exe.execute(cmd("key-1"));

        assertEquals("O-EXISTING", dto.orderNo());
        verify(orderGateway, never()).save(any(Order.class));
        verify(inventoryGateway, never()).reserve(anyString(), any());
    }

    @Test
    @DisplayName("幂等 key 已占位但无结果（处理中）-> 抛 B_IDEMPOTENT_CONFLICT")
    void create_inFlightKeyConflicts() {
        when(idempotencyGateway.find("key-1")).thenReturn(new IdempotencyRecord("key-1", null));

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("key-1")));

        assertEquals(ErrorCode.B_IDEMPOTENT_CONFLICT.getCode(), ex.getCode());
        verify(orderGateway, never()).save(any(Order.class));
    }

    @Test
    @DisplayName("库存预扣失败 -> 抛 B_STOCK_INSUFFICIENT，不推进状态、不写 outbox")
    void create_stockInsufficient() {
        org.mockito.Mockito.doThrow(new BizException(ErrorCode.B_STOCK_INSUFFICIENT, "Stock insufficient"))
                .when(inventoryGateway).reserve(anyString(), any());

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd(null)));

        assertEquals(ErrorCode.B_STOCK_INSUFFICIENT.getCode(), ex.getCode());
        verify(orderGateway, never()).updateStatus(anyString(), any(), any(), any());
        verify(outboxService, never()).enqueue(anyString(), any());
        verify(idempotencyGateway, never()).record(anyString(), anyString());
    }

    @Test
    @DisplayName("幂等记录插入冲突（并发重复请求）-> 补偿释放库存")
    void create_concurrentDuplicateReleasesStock() {
        when(idempotencyGateway.find("key-1")).thenReturn(null);
        when(orderGateway.updateStatus(anyString(), any(), any(), any())).thenReturn(true);
        when(outboxService.enqueue(anyString(), any())).thenReturn("mid");
        org.mockito.Mockito.doThrow(new DuplicateKeyException("dup"))
                .when(idempotencyGateway).record(anyString(), anyString());

        assertThrows(DuplicateKeyException.class, () -> exe.execute(cmd("key-1")));

        ArgumentCaptor<String> orderNoCaptor = ArgumentCaptor.forClass(String.class);
        verify(inventoryGateway).release(orderNoCaptor.capture());
        assertTrue(orderNoCaptor.getValue().startsWith("O"));
    }

    @Test
    @DisplayName("CAS 落空（状态已变）-> 抛 B_ORDER_STATUS_INVALID 并回补库存")
    void create_casMissReleasesStock() {
        when(orderGateway.updateStatus(anyString(), any(), any(), any())).thenReturn(false);

        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd(null)));

        assertEquals(ErrorCode.B_ORDER_STATUS_INVALID.getCode(), ex.getCode());
        verify(inventoryGateway).release(anyString());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("缺少 items -> B_BAD_REQUEST")
    void create_invalidRequest() {
        CreateOrderCmd bad = cmd(null);
        bad.setItems(List.of());

        BizException ex = assertThrows(BizException.class, () -> exe.execute(bad));

        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("明细数量非法（qty<=0）-> B_BAD_REQUEST")
    void create_invalidItem() {
        CreateOrderCmd bad = new CreateOrderCmd();
        bad.setUserId(1001L);
        bad.setItems(List.of(new CreateOrderCmd.OrderItemCmd(1L, "iPhone 16", 599900L, 0)));

        BizException ex = assertThrows(BizException.class, () -> exe.execute(bad));

        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("幂等键超过 64 字符 -> B_BAD_REQUEST")
    void create_keyTooLong() {
        BizException ex = assertThrows(BizException.class, () -> exe.execute(cmd("k".repeat(65))));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }
}
