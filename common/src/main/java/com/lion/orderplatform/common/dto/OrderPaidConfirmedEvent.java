package com.lion.orderplatform.common.dto;

/** 订单支付确认完成事件（支付回调已生效且库存已确认）。 */
public record OrderPaidConfirmedEvent(String orderNo, String payNo) {
}
