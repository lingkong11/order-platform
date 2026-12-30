package com.lion.orderplatform.payment.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.lion.orderplatform.payment.domain.gateway.RefundGateway;
import com.lion.orderplatform.payment.domain.payment.Refund;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * {@link RefundGateway} 实现：t_refund，uk(refund_no)、uk(pay_no, idem_key) 兜底幂等。
 */
@Repository
@RequiredArgsConstructor
public class RefundGatewayImpl implements RefundGateway {

    private final RefundMapper refundMapper;

    @Override
    public void save(Refund refund) {
        refundMapper.insert(RefundConverter.toDO(refund));
    }

    @Override
    public Refund findByPayNoAndIdemKey(String payNo, String idemKey) {
        RefundDO entity = refundMapper.selectOne(new LambdaQueryWrapper<RefundDO>()
                .eq(RefundDO::getPayNo, payNo)
                .eq(RefundDO::getIdemKey, idemKey)
                .last("LIMIT 1"));
        return entity == null ? null : RefundConverter.toDomain(entity);
    }

    @Override
    public List<Refund> findByPayNo(String payNo) {
        return refundMapper.selectList(new LambdaQueryWrapper<RefundDO>()
                        .eq(RefundDO::getPayNo, payNo)
                        .orderByDesc(RefundDO::getCreatedAt))
                .stream()
                .map(RefundConverter::toDomain)
                .toList();
    }
}
