package com.lion.orderplatform.order.domain.order;

/**
 * 金额值对象：单位「分」，不可变，禁止浮点。
 */
public record Money(long cents) {

    public Money {
        if (cents < 0) {
            throw new IllegalArgumentException("money must be >= 0");
        }
    }

    public static Money of(long cents) {
        return new Money(cents);
    }

    public static Money zero() {
        return new Money(0L);
    }

    public Money plus(Money other) {
        return new Money(Math.addExact(cents, other.cents));
    }

    public Money multiply(int qty) {
        return new Money(Math.multiplyExact(cents, (long) qty));
    }
}
