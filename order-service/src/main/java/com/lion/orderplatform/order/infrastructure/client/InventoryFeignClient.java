package com.lion.orderplatform.order.infrastructure.client;

import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.common.dto.OrderNoRequest;
import com.lion.orderplatform.common.dto.ReserveRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 调用 inventory-service 的库存接口（技术层 Feign 客户端，只被 {@link InventoryGatewayImpl} 使用）。
 */
@FeignClient(name = "inventory-service", path = "/api/inventory")
public interface InventoryFeignClient {

    @PostMapping("/reserve")
    Result<Void> reserve(@RequestBody ReserveRequest request);

    @PostMapping("/confirm")
    Result<Void> confirm(@RequestBody OrderNoRequest request);

    @PostMapping("/release")
    Result<Void> release(@RequestBody OrderNoRequest request);

    @PostMapping("/restock")
    Result<Void> restock(@RequestBody OrderNoRequest request);
}
