package com.lion.orderplatform.inventory.controller;

import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.common.dto.OrderNoRequest;
import com.lion.orderplatform.common.dto.ReserveRequest;
import com.lion.orderplatform.common.dto.StockResponse;
import com.lion.orderplatform.inventory.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    @PostMapping("/reserve")
    public Result<Void> reserve(@RequestBody ReserveRequest request) {
        inventoryService.reserve(request);
        return Result.ok();
    }

    @PostMapping("/confirm")
    public Result<Void> confirm(@RequestBody OrderNoRequest request) {
        inventoryService.confirm(request.orderNo());
        return Result.ok();
    }

    @PostMapping("/release")
    public Result<Void> release(@RequestBody OrderNoRequest request) {
        inventoryService.release(request.orderNo());
        return Result.ok();
    }

    @GetMapping("/{skuId}")
    public Result<StockResponse> getStock(@PathVariable Long skuId) {
        return Result.ok(inventoryService.getStock(skuId));
    }
}
