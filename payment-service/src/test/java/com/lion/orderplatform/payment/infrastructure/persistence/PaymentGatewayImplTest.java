package com.lion.orderplatform.payment.infrastructure.persistence;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.payment.domain.payment.Payment;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PaymentGatewayImplTest {

    @Mock
    private PaymentMapper paymentMapper;

    private PaymentGatewayImpl gateway;

    /** Lambda Wrapper 依赖实体 TableInfo 元数据，无 Spring 容器时手动初始化。 */
    @BeforeAll
    static void initLambdaCache() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, PaymentDO.class);
    }

    @BeforeEach
    void setUp() {
        gateway = new PaymentGatewayImpl(paymentMapper);
    }

    private static PaymentDO paymentDO(String payNo, String status) {
        PaymentDO entity = new PaymentDO();
        entity.setId(1L);
        entity.setPayNo(payNo);
        entity.setOrderNo("O1");
        entity.setAmount(1000L);
        entity.setStatus(status);
        entity.setCreatedAt(LocalDateTime.now());
        return entity;
    }

    @Test
    @DisplayName("save: 写入支付单（金额/状态/单号正确）")
    void save_insertsPayment() {
        gateway.save(Payment.create(1L, "P1", "O1", 1000L, LocalDateTime.now()));

        ArgumentCaptor<PaymentDO> captor = ArgumentCaptor.forClass(PaymentDO.class);
        verify(paymentMapper).insert(captor.capture());
        assertEquals("P1", captor.getValue().getPayNo());
        assertEquals("O1", captor.getValue().getOrderNo());
        assertEquals(1000L, captor.getValue().getAmount());
        assertEquals(PaymentStatus.INIT.name(), captor.getValue().getStatus());
        assertNotNull(captor.getValue().getUpdatedAt());
    }

    @Test
    @DisplayName("findByPayNo: 空单号 / 不存在 -> null")
    void findByPayNo_blankOrMissing() {
        when(paymentMapper.selectOne(any())).thenReturn(null);
        assertNull(gateway.findByPayNo(" "));
        assertNull(gateway.findByPayNo("P404"));
    }

    @Test
    @DisplayName("findByPayNo: 存在 -> 领域对象")
    void findByPayNo_found() {
        when(paymentMapper.selectOne(any())).thenReturn(paymentDO("P1", PaymentStatus.SUCCESS.name()));

        Payment payment = gateway.findByPayNo("P1");

        assertEquals("P1", payment.payNo());
        assertEquals(1000L, payment.amount());
        assertEquals(PaymentStatus.SUCCESS, payment.status());
    }

    @Test
    @DisplayName("updateStatus: CAS 成功返回 true")
    void updateStatus_true() {
        when(paymentMapper.update(isNull(), any())).thenReturn(1);
        assertTrue(gateway.updateStatus("P1", PaymentStatus.INIT, PaymentStatus.SUCCESS));
    }

    @Test
    @DisplayName("updateStatus: CAS 落空返回 false")
    void updateStatus_false() {
        when(paymentMapper.update(isNull(), any())).thenReturn(0);
        assertFalse(gateway.updateStatus("P1", PaymentStatus.INIT, PaymentStatus.SUCCESS));
    }

    @Test
    @DisplayName("findByOrderNo: 返回该订单的支付单列表")
    void findByOrderNo_mapsList() {
        when(paymentMapper.selectList(any())).thenReturn(List.of(paymentDO("P1", "SUCCESS"), paymentDO("P2", "INIT")));

        List<Payment> payments = gateway.findByOrderNo("O1");

        assertEquals(2, payments.size());
        assertEquals("P1", payments.get(0).payNo());
        assertEquals(PaymentStatus.INIT, payments.get(1).status());
        verify(paymentMapper, never()).selectById(any());
    }
}
