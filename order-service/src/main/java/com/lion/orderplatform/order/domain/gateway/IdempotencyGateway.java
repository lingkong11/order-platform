package com.lion.orderplatform.order.domain.gateway;

/**
 * 幂等记录（Idempotency-Key → 已创建订单号）。
 */
public interface IdempotencyGateway {

    /** 查询幂等记录；不存在返回 null。记录存在但 {@code orderNo == null} 表示请求仍在处理中。 */
    IdempotencyRecord find(String key);

    /**
     * 记录幂等键与订单号的映射。并发重复请求由唯一索引裁决：
     * 冲突时抛 {@code DuplicateKeyException}，由调用方事务回滚并重查。
     */
    void record(String key, String orderNo);
}
