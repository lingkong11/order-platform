package com.lion.orderplatform.common.enums;

/** 本地消息表（outbox）投递状态。 */
public enum OutboxStatus {
    /** 待投递 / 待重试 */
    PENDING,
    /** 已投递成功 */
    SENT,
    /** 重试超限，进入死信 */
    DEAD
}
