package com.lion.orderplatform.payment.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.common.dto.CreatePaymentRequest;
import com.lion.orderplatform.common.dto.OrderPaidMessage;
import com.lion.orderplatform.common.dto.PaymentResponse;
import com.lion.orderplatform.common.enums.PaymentStatus;
import com.lion.orderplatform.common.mq.Topics;
import com.lion.orderplatform.common.outbox.OutboxService;
import com.lion.orderplatform.payment.entity.PaymentEntity;
import com.lion.orderplatform.payment.mapper.PaymentMapper;
import com.lion.orderplatform.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentServiceImpl.class);

    private final PaymentMapper paymentMapper;
    private final OutboxService outboxService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PaymentResponse createPayment(CreatePaymentRequest request) {
        if (request == null || request.orderNo() == null || request.orderNo().isBlank()
                || request.amount() == null || request.amount() < 0) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo and amount are required");
        }

        PaymentEntity payment = new PaymentEntity();
        payment.setId(SnowflakeIdGenerator.id());
        payment.setPayNo(SnowflakeIdGenerator.no("P"));
        payment.setOrderNo(request.orderNo());
        payment.setAmount(request.amount());
        payment.setStatus(PaymentStatus.INIT.name());
        LocalDateTime now = LocalDateTime.now();
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        paymentMapper.insert(payment);
        return toResponse(payment);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PaymentResponse callback(String payNo, boolean success) {
        PaymentEntity payment = selectByPayNo(payNo);
        if (payment == null) {
            throw new BizException(ErrorCode.B_PAYMENT_NOT_FOUND);
        }
        if (!PaymentStatus.INIT.name().equals(payment.getStatus())) {
            // 幂等：重复回调直接返回当前状态
            return toResponse(payment);
        }

        String targetStatus = success ? PaymentStatus.SUCCESS.name() : PaymentStatus.FAILED.name();
        int updated = paymentMapper.update(null, new LambdaUpdateWrapper<PaymentEntity>()
                .eq(PaymentEntity::getPayNo, payNo)
                .eq(PaymentEntity::getStatus, PaymentStatus.INIT.name())
                .set(PaymentEntity::getStatus, targetStatus)
                .set(PaymentEntity::getUpdatedAt, LocalDateTime.now()));

        if (updated == 1) {
            payment.setStatus(targetStatus);
            payment.setUpdatedAt(LocalDateTime.now());
            if (success) {
                outboxService.enqueue(Topics.ORDER_PAID, new OrderPaidMessage(
                        UUID.randomUUID().toString(), payment.getOrderNo(), payNo, payment.getAmount()));
                log.info("Payment {} succeeded for order {}", payNo, payment.getOrderNo());
            }
        }
        return toResponse(payment);
    }

    @Override
    public PaymentResponse getByPayNo(String payNo) {
        PaymentEntity payment = selectByPayNo(payNo);
        if (payment == null) {
            throw new BizException(ErrorCode.B_PAYMENT_NOT_FOUND);
        }
        return toResponse(payment);
    }

    @Override
    public List<PaymentResponse> listByOrderNo(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo is required");
        }
        return paymentMapper.selectList(new LambdaQueryWrapper<PaymentEntity>()
                        .eq(PaymentEntity::getOrderNo, orderNo)
                        .orderByDesc(PaymentEntity::getCreatedAt))
                .stream()
                .map(PaymentServiceImpl::toResponse)
                .toList();
    }

    private PaymentEntity selectByPayNo(String payNo) {
        if (payNo == null || payNo.isBlank()) {
            return null;
        }
        return paymentMapper.selectOne(new LambdaQueryWrapper<PaymentEntity>()
                .eq(PaymentEntity::getPayNo, payNo)
                .last("LIMIT 1"));
    }

    private static PaymentResponse toResponse(PaymentEntity payment) {
        return new PaymentResponse(payment.getId(), payment.getPayNo(), payment.getOrderNo(),
                payment.getAmount(), payment.getStatus(), payment.getCreatedAt());
    }
}
