package com.lion.orderplatform.order.infrastructure.client;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.common.SysException;
import com.lion.orderplatform.common.dto.OrderNoRequest;
import com.lion.orderplatform.common.dto.ReserveRequest;
import com.lion.orderplatform.order.domain.gateway.InventoryGateway;
import com.lion.orderplatform.order.domain.order.OrderItem;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * {@link InventoryGateway} 的 Feign 实现：把远程调用结果/异常翻译成领域语言（BizException / SysException）。
 */
@Repository
@RequiredArgsConstructor
public class InventoryGatewayImpl implements InventoryGateway {

    private final InventoryFeignClient inventoryFeignClient;

    @Override
    public void reserve(String orderNo, List<OrderItem> items) {
        List<ReserveRequest.ReserveItem> reserveItems = items.stream()
                .map(i -> new ReserveRequest.ReserveItem(i.skuId(), i.qty()))
                .toList();
        Result<Void> result;
        try {
            result = inventoryFeignClient.reserve(new ReserveRequest(orderNo, reserveItems));
        } catch (FeignException e) {
            throw new SysException(ErrorCode.S_DEPENDENCY_UNAVAILABLE, "库存服务不可用", e);
        }
        if (result == null || !result.isSuccess()) {
            throw new BizException(ErrorCode.B_STOCK_INSUFFICIENT,
                    result == null ? "库存服务不可用" : result.message());
        }
    }

    @Override
    public void confirm(String orderNo) {
        try {
            Result<Void> result = inventoryFeignClient.confirm(new OrderNoRequest(orderNo));
            if (result == null || !result.isSuccess()) {
                throw new SysException(ErrorCode.S_DEPENDENCY_UNAVAILABLE, "库存确认失败");
            }
        } catch (FeignException e) {
            throw new SysException(ErrorCode.S_DEPENDENCY_UNAVAILABLE, "库存服务不可用", e);
        }
    }

    @Override
    public void restock(String orderNo) {
        try {
            Result<Void> result = inventoryFeignClient.restock(new OrderNoRequest(orderNo));
            if (result == null || !result.isSuccess()) {
                throw new SysException(ErrorCode.S_DEPENDENCY_UNAVAILABLE, "库存回补失败");
            }
        } catch (FeignException e) {
            throw new SysException(ErrorCode.S_DEPENDENCY_UNAVAILABLE, "库存服务不可用", e);
        }
    }

    @Override
    public void release(String orderNo) {
        try {
            Result<Void> result = inventoryFeignClient.release(new OrderNoRequest(orderNo));
            if (result == null || !result.isSuccess()) {
                throw new SysException(ErrorCode.S_DEPENDENCY_UNAVAILABLE, "库存释放失败");
            }
        } catch (FeignException e) {
            throw new SysException(ErrorCode.S_DEPENDENCY_UNAVAILABLE, "库存服务不可用", e);
        }
    }
}
