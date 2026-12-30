package com.lion.orderplatform.order.testsupport;

import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.order.OrderItem;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 内存版库存网关（线程安全）：记录预扣 / 确认 / 释放调用次数与当前仍占用的订单集合。
 */
public class FakeInventoryGateway implements InventoryGateway {

    private final Set<String> reserved = ConcurrentHashMap.newKeySet();
    private final AtomicInteger reserveCalls = new AtomicInteger();
    private final AtomicInteger confirmCalls = new AtomicInteger();
    private final AtomicInteger releaseCalls = new AtomicInteger();
    private final AtomicInteger restockCalls = new AtomicInteger();

    @Override
    public void reserve(String orderNo, List<OrderItem> items) {
        reserveCalls.incrementAndGet();
        reserved.add(orderNo);
    }

    @Override
    public void confirm(String orderNo) {
        confirmCalls.incrementAndGet();
    }

    @Override
    public void release(String orderNo) {
        releaseCalls.incrementAndGet();
        reserved.remove(orderNo);
    }

    @Override
    public void restock(String orderNo) {
        restockCalls.incrementAndGet();
    }

    public int activeReservations() {
        return reserved.size();
    }

    public int reserveCalls() {
        return reserveCalls.get();
    }

    public int confirmCalls() {
        return confirmCalls.get();
    }

    public int releaseCalls() {
        return releaseCalls.get();
    }

    public int restockCalls() {
        return restockCalls.get();
    }
}
