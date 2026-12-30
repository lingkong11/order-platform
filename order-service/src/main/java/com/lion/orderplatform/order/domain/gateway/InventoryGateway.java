package com.lion.orderplatform.order.domain.gateway;

import com.lion.orderplatform.order.domain.order.OrderItem;

import java.util.List;

/**
 * 库存域能力（预扣 / 确认 / 释放）。实现方负责远程调用与异常翻译。
 */
public interface InventoryGateway {

    /** 预扣库存；库存不足等业务失败抛 {@code BizException}，依赖不可用抛 {@code SysException}。 */
    void reserve(String orderNo, List<OrderItem> items);

    /** 支付成功后确认预扣（RESERVED → CONFIRMED）。 */
    void confirm(String orderNo);

    /** 取消 / 超时后释放预扣（RESERVED → RELEASED 并回补库存）。 */
    void release(String orderNo);

    /** 全额退款后回补已确认的预扣（CONFIRMED → RELEASED 并回补库存），幂等。 */
    void restock(String orderNo);
}
