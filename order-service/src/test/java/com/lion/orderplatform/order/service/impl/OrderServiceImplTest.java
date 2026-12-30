package com.lion.orderplatform.order.service.impl;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.common.consume.ConsumedMessageEntity;
import com.lion.orderplatform.common.consume.ConsumedMessageMapper;
import com.lion.orderplatform.common.dto.CreateOrderRequest;
import com.lion.orderplatform.common.dto.OrderNoRequest;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.dto.OrderResponse;
import com.lion.orderplatform.common.dto.OrderPaidConfirmedEvent;
import com.lion.orderplatform.common.dto.OrderCancelledEvent;
import com.lion.orderplatform.common.dto.OrderCreatedEvent;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.order.config.OrderProperties;
import com.lion.orderplatform.order.entity.IdempotentEntity;
import com.lion.orderplatform.order.entity.OrderEntity;
import com.lion.orderplatform.order.entity.OrderItemEntity;
import com.lion.orderplatform.order.feign.InventoryClient;
import com.lion.orderplatform.order.mapper.IdempotentMapper;
import com.lion.orderplatform.order.mapper.OrderItemMapper;
import com.lion.orderplatform.order.mapper.OrderMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.BeforeAll;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    @Mock
    private OrderMapper orderMapper;
    @Mock
    private OrderItemMapper orderItemMapper;
    @Mock
    private IdempotentMapper idempotentMapper;
    @Mock
    private ConsumedMessageMapper consumedMessageMapper;
    @Mock
    private OutboxService outboxService;
    @Mock
    private InventoryClient inventoryClient;
    @Mock
    private RocketMQTemplate rocketMQTemplate;

    private OrderServiceImpl service;

    /** MyBatis-Plus 的 Lambda Wrapper 需要实体的 TableInfo 元数据，单测无 Spring 容器时手动初始化。 */
    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, OrderEntity.class);
        TableInfoHelper.initTableInfo(assistant, OrderItemEntity.class);
        TableInfoHelper.initTableInfo(assistant, IdempotentEntity.class);
    }

    @BeforeEach
    void setUp() {
        OrderProperties properties = new OrderProperties();
        properties.setExpireMinutes(30);
        service = new OrderServiceImpl(orderMapper, orderItemMapper, idempotentMapper, consumedMessageMapper,
                outboxService, inventoryClient, rocketMQTemplate, properties);
    }

    private static CreateOrderRequest request() {
        return new CreateOrderRequest(1001L, List.of(
                new CreateOrderRequest.OrderItemRequest(1L, "iPhone 16", 599900L, 2)));
    }

    private static OrderEntity order(String orderNo, String status) {
        OrderEntity entity = new OrderEntity();
        entity.setId(1L);
        entity.setOrderNo(orderNo);
        entity.setUserId(1001L);
        entity.setTotalAmount(1199800L);
        entity.setStatus(status);
        entity.setExpireAt(LocalDateTime.now().plusMinutes(30));
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        return entity;
    }

    // ------------------------------------------------------------ create

    @Test
    @DisplayName("createOrder: 成功路径 -> 预扣库存、状态推进、写 outbox、记录幂等")
    void createOrder_happyPath() {
        when(idempotentMapper.selectById("key-1")).thenReturn(null);
        when(orderMapper.insert(any(OrderEntity.class))).thenReturn(1);
        when(orderItemMapper.insert(any(OrderItemEntity.class))).thenReturn(1);
        when(inventoryClient.reserve(any())).thenReturn(Result.ok());
        when(orderMapper.update(isNull(), any())).thenReturn(1);
        when(outboxService.enqueue(anyString(), any())).thenReturn("mid");

        OrderResponse response = service.createOrder(request(), "key-1");

        assertEquals(OrderStatus.PENDING_PAYMENT.name(), response.status());
        assertEquals(1199800L, response.totalAmount());
        assertTrue(response.orderNo().startsWith("O"));

        verify(inventoryClient).reserve(any());
        verify(orderMapper, times(1)).update(isNull(), any());
        verify(outboxService).enqueue(eq(Topics.ORDER_CREATED), any(OrderCreatedEvent.class));

        ArgumentCaptor<IdempotentEntity> captor = ArgumentCaptor.forClass(IdempotentEntity.class);
        verify(idempotentMapper).insert(captor.capture());
        assertEquals("key-1", captor.getValue().getIdemKey());
        assertEquals(response.orderNo(), captor.getValue().getResultRef());
    }

    @Test
    @DisplayName("createOrder: 相同幂等 key 返回已有订单，不重复创建")
    void createOrder_replaysExistingOrder() {
        IdempotentEntity record = new IdempotentEntity();
        record.setIdemKey("key-1");
        record.setResultRef("O-EXISTING");
        when(idempotentMapper.selectById("key-1")).thenReturn(record);
        when(orderMapper.selectOne(any())).thenReturn(order("O-EXISTING", OrderStatus.PENDING_PAYMENT.name()));
        when(orderItemMapper.selectList(any())).thenReturn(List.of());

        OrderResponse response = service.createOrder(request(), "key-1");

        assertEquals("O-EXISTING", response.orderNo());
        verify(orderMapper, never()).insert(any(OrderEntity.class));
        verify(inventoryClient, never()).reserve(any());
    }

    @Test
    @DisplayName("createOrder: 幂等 key 已存在但尚未有结果 -> 409 冲突")
    void createOrder_inFlightIdempotentKeyConflicts() {
        IdempotentEntity record = new IdempotentEntity();
        record.setIdemKey("key-1");
        when(idempotentMapper.selectById("key-1")).thenReturn(record);

        BizException ex = assertThrows(BizException.class, () -> service.createOrder(request(), "key-1"));
        assertEquals(ErrorCode.IDEMPOTENT_CONFLICT.getCode(), ex.getCode());
        verify(orderMapper, never()).insert(any(OrderEntity.class));
    }

    @Test
    @DisplayName("createOrder: 库存预扣失败 -> 抛出 STOCK_INSUFFICIENT，不更新状态")
    void createOrder_stockInsufficient() {
        when(orderMapper.insert(any(OrderEntity.class))).thenReturn(1);
        when(orderItemMapper.insert(any(OrderItemEntity.class))).thenReturn(1);
        when(inventoryClient.reserve(any()))
                .thenReturn(Result.fail(ErrorCode.STOCK_INSUFFICIENT.getCode(), "Stock insufficient"));

        BizException ex = assertThrows(BizException.class, () -> service.createOrder(request(), null));

        assertEquals(ErrorCode.STOCK_INSUFFICIENT.getCode(), ex.getCode());
        verify(orderMapper, never()).update(isNull(), any());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("createOrder: 幂等记录插入冲突（并发重复请求）-> 补偿释放库存")
    void createOrder_concurrentDuplicateReleasesStock() {
        when(idempotentMapper.selectById("key-1")).thenReturn(null);
        when(orderMapper.insert(any(OrderEntity.class))).thenReturn(1);
        when(orderItemMapper.insert(any(OrderItemEntity.class))).thenReturn(1);
        when(inventoryClient.reserve(any())).thenReturn(Result.ok());
        when(orderMapper.update(isNull(), any())).thenReturn(1);
        when(outboxService.enqueue(anyString(), any())).thenReturn("mid");
        when(idempotentMapper.insert(any(IdempotentEntity.class))).thenThrow(new DuplicateKeyException("dup"));

        assertThrows(DuplicateKeyException.class, () -> service.createOrder(request(), "key-1"));

        verify(inventoryClient).release(any(OrderNoRequest.class));
    }

    @Test
    @DisplayName("createOrder: 缺少 items -> BAD_REQUEST")
    void createOrder_invalidRequest() {
        BizException ex = assertThrows(BizException.class,
                () -> service.createOrder(new CreateOrderRequest(1001L, List.of()), null));
        assertEquals(ErrorCode.BAD_REQUEST.getCode(), ex.getCode());
    }

    // ----------------------------------------------------------- timeout

    @Test
    @DisplayName("handleTimeout: PENDING_PAYMENT 已过期 -> 取消 + 释放库存 + 写 outbox")
    void handleTimeout_cancelsPendingPayment() {
        when(consumedMessageMapper.selectById("timeout:O1")).thenReturn(null);
        when(orderMapper.selectOne(any())).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT.name()));
        when(orderMapper.update(isNull(), any())).thenReturn(1);

        service.handleTimeout("O1");

        verify(inventoryClient).release(eq(new OrderNoRequest("O1")));
        verify(outboxService).enqueue(eq(Topics.ORDER_CANCELLED), any(OrderCancelledEvent.class));
        verify(consumedMessageMapper).insert(any(ConsumedMessageEntity.class));
    }

    @Test
    @DisplayName("handleTimeout: 已支付订单 -> 忽略，不释放库存")
    void handleTimeout_ignoresPaidOrder() {
        when(consumedMessageMapper.selectById("timeout:O1")).thenReturn(null);
        when(orderMapper.selectOne(any())).thenReturn(order("O1", OrderStatus.PAID.name()));

        service.handleTimeout("O1");

        verify(inventoryClient, never()).release(any());
        verify(orderMapper, never()).update(isNull(), any());
        verify(consumedMessageMapper).insert(any(ConsumedMessageEntity.class));
    }

    @Test
    @DisplayName("handleTimeout: 消息已消费过 -> 直接返回（消费幂等）")
    void handleTimeout_idempotentOnDuplicateDelivery() {
        when(consumedMessageMapper.selectById("timeout:O1")).thenReturn(new ConsumedMessageEntity());

        service.handleTimeout("O1");

        verify(orderMapper, never()).selectOne(any());
        verify(inventoryClient, never()).release(any());
    }

    @Test
    @DisplayName("handleTimeout: 订单不存在 -> 记录已消费并返回")
    void handleTimeout_orderMissing() {
        when(consumedMessageMapper.selectById("timeout:O1")).thenReturn(null);
        when(orderMapper.selectOne(any())).thenReturn(null);

        service.handleTimeout("O1");

        verify(inventoryClient, never()).release(any());
        verify(consumedMessageMapper).insert(any(ConsumedMessageEntity.class));
    }

    // -------------------------------------------------------------- paid

    @Test
    @DisplayName("handlePaid: PENDING_PAYMENT -> PAID，确认库存并写 outbox")
    void handlePaid_confirmsStockAndMarksPaid() {
        when(consumedMessageMapper.selectById("m1")).thenReturn(null);
        when(orderMapper.selectOne(any())).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT.name()));
        when(orderMapper.update(isNull(), any())).thenReturn(1);

        service.handlePaid(new OrderPaidMessage("m1", "O1", "P1", 1199800L));

        verify(inventoryClient).confirm(eq(new OrderNoRequest("O1")));
        verify(outboxService).enqueue(eq(Topics.ORDER_PAID_CONFIRMED), any(OrderPaidConfirmedEvent.class));
        verify(consumedMessageMapper).insert(any(ConsumedMessageEntity.class));
    }

    @Test
    @DisplayName("handlePaid: 重复消息 -> 直接返回（消费幂等）")
    void handlePaid_idempotentOnDuplicateMessage() {
        when(consumedMessageMapper.selectById("m1")).thenReturn(new ConsumedMessageEntity());

        service.handlePaid(new OrderPaidMessage("m1", "O1", "P1", 1199800L));

        verify(orderMapper, never()).selectOne(any());
        verify(inventoryClient, never()).confirm(any());
    }

    @Test
    @DisplayName("handlePaid: 订单已是 PAID -> 不重复确认库存")
    void handlePaid_alreadyPaid() {
        when(consumedMessageMapper.selectById("m1")).thenReturn(null);
        when(orderMapper.selectOne(any())).thenReturn(order("O1", OrderStatus.PAID.name()));

        service.handlePaid(new OrderPaidMessage("m1", "O1", "P1", 1199800L));

        verify(inventoryClient, never()).confirm(any());
        verify(consumedMessageMapper).insert(any(ConsumedMessageEntity.class));
    }

    @Test
    @DisplayName("handlePaid: 订单不存在 -> 抛出异常让 MQ 重试")
    void handlePaid_orderNotFoundThrows() {
        when(consumedMessageMapper.selectById("m1")).thenReturn(null);
        when(orderMapper.selectOne(any())).thenReturn(null);

        assertThrows(BizException.class, () -> service.handlePaid(new OrderPaidMessage("m1", "O1", "P1", 100L)));
    }

    // ------------------------------------------------------------ cancel

    @Test
    @DisplayName("cancel: PENDING_PAYMENT 可取消 -> 释放库存 + 写 outbox")
    void cancel_releasesStockAndWritesOutbox() {
        when(orderMapper.selectOne(any())).thenReturn(order("O1", OrderStatus.PENDING_PAYMENT.name()));
        when(orderMapper.update(isNull(), any())).thenReturn(1);
        when(orderItemMapper.selectList(any())).thenReturn(List.of());

        OrderResponse response = service.cancel("O1");

        assertNotNull(response);
        verify(inventoryClient).release(eq(new OrderNoRequest("O1")));
        verify(outboxService).enqueue(eq(Topics.ORDER_CANCELLED), any(OrderCancelledEvent.class));
    }

    @Test
    @DisplayName("cancel: 已支付订单不可取消")
    void cancel_paidOrderRejected() {
        when(orderMapper.selectOne(any())).thenReturn(order("O1", OrderStatus.PAID.name()));

        BizException ex = assertThrows(BizException.class, () -> service.cancel("O1"));
        assertEquals(ErrorCode.ORDER_STATUS_INVALID.getCode(), ex.getCode());
        verify(inventoryClient, never()).release(any());
    }

    @Test
    @DisplayName("cancel: 订单不存在")
    void cancel_orderNotFound() {
        when(orderMapper.selectOne(any())).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> service.cancel("O404"));
        assertEquals(ErrorCode.ORDER_NOT_FOUND.getCode(), ex.getCode());
    }
}
