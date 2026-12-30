package com.lion.orderplatform.order.domain.order;

/**
 * 订单明细（下单时的商品快照：名称 / 单价 / 数量）。
 */
public class OrderItem {

    private final Long skuId;
    private final String skuName;
    private final Money price;
    private final int qty;

    public OrderItem(Long skuId, String skuName, Money price, int qty) {
        this.skuId = skuId;
        this.skuName = skuName;
        this.price = price;
        this.qty = qty;
    }

    public Long skuId() {
        return skuId;
    }

    public String skuName() {
        return skuName;
    }

    public Money price() {
        return price;
    }

    public int qty() {
        return qty;
    }

    /** 小计 = 单价 × 数量。 */
    public Money subtotal() {
        return price.multiply(qty);
    }
}
