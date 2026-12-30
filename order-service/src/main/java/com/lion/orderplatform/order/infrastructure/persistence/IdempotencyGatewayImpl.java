package com.lion.orderplatform.order.infrastructure.persistence;

import com.lion.orderplatform.order.domain.gateway.IdempotencyGateway;
import com.lion.orderplatform.order.domain.gateway.IdempotencyRecord;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;

/**
 * {@link IdempotencyGateway} 实现：t_idempotent 主键唯一约束兜底并发重复请求。
 */
@Repository
@RequiredArgsConstructor
public class IdempotencyGatewayImpl implements IdempotencyGateway {

    private static final String BIZ_TYPE = "CREATE_ORDER";

    private final IdempotentMapper idempotentMapper;

    @Override
    public IdempotencyRecord find(String key) {
        IdempotentDO record = idempotentMapper.selectById(key);
        if (record == null) {
            return null;
        }
        return new IdempotencyRecord(record.getIdemKey(), record.getResultRef());
    }

    @Override
    public void record(String key, String orderNo) {
        IdempotentDO record = new IdempotentDO();
        record.setIdemKey(key);
        record.setBizType(BIZ_TYPE);
        record.setResultRef(orderNo);
        record.setCreatedAt(LocalDateTime.now());
        idempotentMapper.insert(record);
    }
}
