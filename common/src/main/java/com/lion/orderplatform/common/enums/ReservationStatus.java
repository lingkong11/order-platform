package com.lion.orderplatform.common.enums;

/** 库存预扣流水状态。 */
public enum ReservationStatus {
    /** 已预扣，等待支付确认 */
    RESERVED,
    /** 已确认扣减（支付成功） */
    CONFIRMED,
    /** 已释放（取消 / 超时） */
    RELEASED
}
