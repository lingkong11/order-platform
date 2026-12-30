package com.lion.orderplatform.order.app.executor.query;

import com.lion.orderplatform.order.domain.gateway.OrderGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/** 查询已过期未支付的订单号（超时扫描兜底任务用）。 */
@Component
@RequiredArgsConstructor
public class ExpiredOrdersQryExe {

    private final OrderGateway orderGateway;

    public List<String> execute(int limit) {
        return orderGateway.findExpiredPending(limit).stream()
                .map(order -> order.orderNo())
                .toList();
    }
}
