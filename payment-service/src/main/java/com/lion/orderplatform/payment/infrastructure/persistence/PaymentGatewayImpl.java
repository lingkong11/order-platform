package com.lion.orderplatform.payment.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.payment.domain.gateway.PaymentGateway;
import com.lion.orderplatform.payment.domain.payment.Payment;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * {@link PaymentGateway} 实现（MyBatis-Plus）。
 */
@Repository
@RequiredArgsConstructor
public class PaymentGatewayImpl implements PaymentGateway {

    private final PaymentMapper paymentMapper;

    @Override
    public void save(Payment payment) {
        paymentMapper.insert(PaymentConverter.toDO(payment));
    }

    @Override
    public Payment findByPayNo(String payNo) {
        if (payNo == null || payNo.isBlank()) {
            return null;
        }
        PaymentDO entity = paymentMapper.selectOne(new LambdaQueryWrapper<PaymentDO>()
                .eq(PaymentDO::getPayNo, payNo)
                .last("LIMIT 1"));
        return entity == null ? null : PaymentConverter.toDomain(entity);
    }

    @Override
    public boolean updateStatus(String payNo, PaymentStatus from, PaymentStatus to) {
        int updated = paymentMapper.update(null, new LambdaUpdateWrapper<PaymentDO>()
                .eq(PaymentDO::getPayNo, payNo)
                .eq(PaymentDO::getStatus, from.name())
                .set(PaymentDO::getStatus, to.name())
                .set(PaymentDO::getUpdatedAt, LocalDateTime.now()));
        return updated == 1;
    }

    @Override
    public boolean reserveRefund(String payNo, long refundAmount) {
        int updated = paymentMapper.update(null, new LambdaUpdateWrapper<PaymentDO>()
                .eq(PaymentDO::getPayNo, payNo)
                .eq(PaymentDO::getStatus, PaymentStatus.SUCCESS.name())
                .apply("refunded_amount + {0} <= amount", refundAmount)
                .setSql("refunded_amount = refunded_amount + " + refundAmount)
                .set(PaymentDO::getUpdatedAt, LocalDateTime.now()));
        return updated == 1;
    }

    @Override
    public List<Payment> findByOrderNo(String orderNo) {
        return paymentMapper.selectList(new LambdaQueryWrapper<PaymentDO>()
                        .eq(PaymentDO::getOrderNo, orderNo)
                        .orderByDesc(PaymentDO::getCreatedAt))
                .stream()
                .map(PaymentConverter::toDomain)
                .toList();
    }
}
