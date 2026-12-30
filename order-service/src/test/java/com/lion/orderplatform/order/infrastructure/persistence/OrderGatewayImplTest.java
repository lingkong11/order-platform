package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lion.orderplatform.common.enums.OrderStatus;
import com.lion.orderplatform.order.domain.gateway.OrderStatusLogGateway;
import com.lion.orderplatform.order.domain.order.Money;
import com.lion.orderplatform.order.domain.order.Order;
import com.lion.orderplatform.order.domain.order.OrderItem;
import com.lion.orderplatform.order.domain.order.OrderStatusLog;
import com.lion.orderplatform.order.domain.order.StatusChangeReason;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderGatewayImplTest {

    @Mock
    private OrderMapper orderMapper;
    @Mock
    private OrderItemMapper orderItemMapper;
    @Mock
    private OrderStatusLogGateway orderStatusLogGateway;

    private OrderGatewayImpl gateway;

    /** MyBatis-Plus 的 Lambda Wrapper 需要实体的 TableInfo 元数据，单测无 Spring 容器时手动初始化。 */
    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, OrderDO.class);
        TableInfoHelper.initTableInfo(assistant, OrderItemDO.class);
    }

    @BeforeEach
    void setUp() {
        gateway = new OrderGatewayImpl(orderMapper, orderItemMapper, orderStatusLogGateway);
    }

    @Test
    @DisplayName("updateStatus: CAS 成功 -> 同一事务内追加一条状态流水（from/to/reason 精确）")
    void updateStatus_successAppendsLog() {
        when(orderMapper.update(isNull(), any())).thenReturn(1);

        boolean updated = gateway.updateStatus("O1", OrderStatus.PENDING_PAYMENT, OrderStatus.PAID,
                StatusChangeReason.PAYMENT);

        assertTrue(updated);
        ArgumentCaptor<OrderStatusLog> captor = ArgumentCaptor.forClass(OrderStatusLog.class);
        verify(orderStatusLogGateway).append(captor.capture());
        OrderStatusLog log = captor.getValue();
        assertNotNull(log.id());
        assertEquals("O1", log.orderNo());
        assertEquals(OrderStatus.PENDING_PAYMENT, log.fromStatus());
        assertEquals(OrderStatus.PAID, log.toStatus());
        assertEquals(StatusChangeReason.PAYMENT, log.reason());
        assertNotNull(log.createdAt());
    }

    @Test
    @DisplayName("updateStatus: CAS 落空 -> 返回 false 且不写流水")
    void updateStatus_casMissWritesNoLog() {
        when(orderMapper.update(isNull(), any())).thenReturn(0);

        boolean updated = gateway.updateStatus("O1", OrderStatus.PENDING_PAYMENT, OrderStatus.PAID,
                StatusChangeReason.PAYMENT);

        assertFalse(updated);
        verify(orderStatusLogGateway, never()).append(any());
    }

    @Test
    @DisplayName("findByOrderNo: 订单不存在 -> null（不查明细）")
    void findByOrderNo_missing() {
        when(orderMapper.selectOne(any())).thenReturn(null);

        Order order = gateway.findByOrderNo("O404");

        assertEquals(null, order);
        verify(orderItemMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("findByOrderNo: 装配订单与明细（金额由分还原为 Money）")
    void findByOrderNo_mapsOrderAndItems() {
        OrderDO orderDO = new OrderDO();
        orderDO.setId(1L);
        orderDO.setOrderNo("O1");
        orderDO.setUserId(1001L);
        orderDO.setTotalAmount(1199800L);
        orderDO.setStatus(OrderStatus.PENDING_PAYMENT.name());
        orderDO.setExpireAt(LocalDateTime.now().plusMinutes(30));
        orderDO.setCreatedAt(LocalDateTime.now());
        OrderItemDO itemDO = new OrderItemDO();
        itemDO.setId(1L);
        itemDO.setOrderNo("O1");
        itemDO.setSkuId(1L);
        itemDO.setSkuName("iPhone 16");
        itemDO.setPrice(599900L);
        itemDO.setQty(2);
        when(orderMapper.selectOne(any())).thenReturn(orderDO);
        when(orderItemMapper.selectList(any())).thenReturn(List.of(itemDO));

        Order order = gateway.findByOrderNo("O1");

        assertNotNull(order);
        assertEquals("O1", order.orderNo());
        assertEquals(1199800L, order.totalAmount().cents());
        assertEquals(OrderStatus.PENDING_PAYMENT, order.status());
        assertEquals(1, order.items().size());
        assertEquals(599900L, order.items().get(0).price().cents());
        assertEquals(2, order.items().get(0).qty());
    }

    @Test
    @DisplayName("save: 写入订单与全部明细（明细逐条生成 id）")
    void save_insertsOrderAndItems() {
        LocalDateTime now = LocalDateTime.now();
        Order order = Order.create(1L, "O1", 1001L,
                List.of(new OrderItem(1L, "A", Money.of(100L), 1),
                        new OrderItem(2L, "B", Money.of(200L), 1)),
                now, now.plusMinutes(30));

        gateway.save(order);

        verify(orderMapper, times(1)).insert(any(OrderDO.class));
        verify(orderItemMapper, times(2)).insert(any(OrderItemDO.class));
    }
}
