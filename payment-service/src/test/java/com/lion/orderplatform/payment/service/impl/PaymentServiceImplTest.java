package com.lion.orderplatform.payment.service.impl;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.dto.CreatePaymentRequest;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.dto.PaymentResponse;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.payment.entity.PaymentEntity;
import com.lion.orderplatform.payment.mapper.PaymentMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentServiceImplTest {

    @Mock
    private PaymentMapper paymentMapper;
    @Mock
    private OutboxService outboxService;

    private PaymentServiceImpl service;

    /** Lambda Wrapper 依赖实体 TableInfo 元数据，无 Spring 容器时手动初始化。 */
    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, PaymentEntity.class);
    }

    @BeforeEach
    void setUp() {
        service = new PaymentServiceImpl(paymentMapper, outboxService);
    }

    private static PaymentEntity payment(String payNo, String status) {
        PaymentEntity p = new PaymentEntity();
        p.setId(1L);
        p.setPayNo(payNo);
        p.setOrderNo("O1");
        p.setAmount(1000L);
        p.setStatus(status);
        return p;
    }

    @Test
    @DisplayName("createPayment: 生成 P 前缀支付单号，状态 INIT")
    void createPayment_generatesPayNo() {
        when(paymentMapper.insert(any(PaymentEntity.class))).thenReturn(1);

        PaymentResponse response = service.createPayment(new CreatePaymentRequest("O1", 1000L));

        assertTrue(response.payNo().startsWith("P"));
        assertEquals(PaymentStatus.INIT.name(), response.status());
        assertEquals("O1", response.orderNo());
        verify(paymentMapper).insert(any(PaymentEntity.class));
    }

    @Test
    @DisplayName("createPayment: 缺少 orderNo -> BAD_REQUEST")
    void createPayment_invalidRequest() {
        BizException ex = assertThrows(BizException.class,
                () -> service.createPayment(new CreatePaymentRequest(null, 100L)));
        assertEquals(ErrorCode.B_BAD_REQUEST.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("callback: 成功 -> SUCCESS 并通过 outbox 发布 ORDER_PAID 事件")
    void callback_success_publishesOrderPaidEvent() {
        when(paymentMapper.selectOne(any())).thenReturn(payment("P1", PaymentStatus.INIT.name()));
        when(paymentMapper.update(isNull(), any())).thenReturn(1);

        PaymentResponse response = service.callback("P1", true);

        assertEquals(PaymentStatus.SUCCESS.name(), response.status());

        ArgumentCaptor<OrderPaidMessage> captor = ArgumentCaptor.forClass(OrderPaidMessage.class);
        verify(outboxService).enqueue(eq(Topics.ORDER_PAID), captor.capture());
        assertEquals("O1", captor.getValue().orderNo());
        assertEquals("P1", captor.getValue().payNo());
        assertEquals(1000L, captor.getValue().amount());
    }

    @Test
    @DisplayName("callback: 重复回调（已 SUCCESS）-> 幂等返回，不重复发消息")
    void callback_idempotentWhenAlreadyProcessed() {
        when(paymentMapper.selectOne(any())).thenReturn(payment("P1", PaymentStatus.SUCCESS.name()));

        PaymentResponse response = service.callback("P1", true);

        assertEquals(PaymentStatus.SUCCESS.name(), response.status());
        verify(paymentMapper, never()).update(isNull(), any());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("callback: 失败 -> FAILED，不发 ORDER_PAID")
    void callback_failed_noEvent() {
        when(paymentMapper.selectOne(any())).thenReturn(payment("P1", PaymentStatus.INIT.name()));
        when(paymentMapper.update(isNull(), any())).thenReturn(1);

        PaymentResponse response = service.callback("P1", false);

        assertEquals(PaymentStatus.FAILED.name(), response.status());
        verify(outboxService, never()).enqueue(anyString(), any());
    }

    @Test
    @DisplayName("callback: 支付单不存在 -> PAYMENT_NOT_FOUND")
    void callback_paymentNotFound() {
        when(paymentMapper.selectOne(any())).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> service.callback("P404", true));
        assertEquals(ErrorCode.B_PAYMENT_NOT_FOUND.getCode(), ex.getCode());
    }

    @Test
    @DisplayName("callback: 并发更新落空（另一回调已处理）-> 不重复发布事件")
    void callback_concurrentUpdateLost() {
        when(paymentMapper.selectOne(any())).thenReturn(payment("P1", PaymentStatus.INIT.name()));
        when(paymentMapper.update(isNull(), any())).thenReturn(0);

        service.callback("P1", true);

        verify(outboxService, never()).enqueue(anyString(), any());
    }
}
