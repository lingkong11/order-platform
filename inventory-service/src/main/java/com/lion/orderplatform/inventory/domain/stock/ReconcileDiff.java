package com.lion.orderplatform.inventory.domain.stock;

import java.time.LocalDateTime;

/** 对账差异：数据库（权威）与缓存/下游的实际值不一致的一条记录。 */
public class ReconcileDiff {

    private final Long id;
    private final String bizType;
    private final String bizId;
    private final long expected;
    private final long actual;
    private final long diff;
    private final ReconcileStatus status;
    private final LocalDateTime createdAt;
    private final LocalDateTime updatedAt;

    public ReconcileDiff(Long id, String bizType, String bizId, long expected, long actual,
                         ReconcileStatus status, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.bizType = bizType;
        this.bizId = bizId;
        this.expected = expected;
        this.actual = actual;
        this.diff = expected - actual;
        this.status = status;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public Long id() {
        return id;
    }

    public String bizType() {
        return bizType;
    }

    public String bizId() {
        return bizId;
    }

    public long expected() {
        return expected;
    }

    public long actual() {
        return actual;
    }

    public long diff() {
        return diff;
    }

    public ReconcileStatus status() {
        return status;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    public LocalDateTime updatedAt() {
        return updatedAt;
    }
}
