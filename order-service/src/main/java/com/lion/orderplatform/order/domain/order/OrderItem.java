package com.lion.orderplatform.order.domain.order;

/**
 * 订单明细（下单时的商品快照：名称 / 单价 / 数量 / 分摊折扣）。
 */
public class OrderItem {

    private final Long skuId;
    private final String skuName;
    private final Money price;
    private final int qty;
    /** 分摊到本行的优惠金额（分），由 PriceCalculator 按最大余数法计算 */
    private final long discountAmount;

    public OrderItem(Long skuId, String skuName, Money price, int qty) {
        this(skuId, skuName, price, qty, 0L);
    }

    public OrderItem(Long skuId, String skuName, Money price, int qty, long discountAmount) {
        this.skuId = skuId;
        this.skuName = skuName;
        this.price = price;
        this.qty = qty;
        this.discountAmount = discountAmount;
    }

    /** 返回带分摊折扣的副本（快照写入订单时使用）。 */
    public OrderItem withDiscount(long discount) {
        return new OrderItem(skuId, skuName, price, qty, discount);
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

    /** 小计（原价） = 单价 × 数量。 */
    public Money subtotal() {
        return price.multiply(qty);
    }

    public long discountAmount() {
        return discountAmount;
    }

    /** 行应付 = 原价小计 - 分摊折扣。 */
    public Money payable() {
        return Money.of(subtotal().cents() - discountAmount);
    }
}
