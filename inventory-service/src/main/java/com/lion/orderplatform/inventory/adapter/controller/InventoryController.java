package com.lion.orderplatform.inventory.adapter.controller;

import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.common.dto.OrderNoRequest;
import com.lion.orderplatform.common.dto.ReserveRequest;
import com.lion.orderplatform.inventory.app.InventoryServiceI;
import com.lion.orderplatform.inventory.app.dto.ReserveStockCmd;
import com.lion.orderplatform.inventory.app.dto.ReconcileDiffDTO;
import com.lion.orderplatform.inventory.app.dto.StockDTO;

import java.util.List;
import io.micrometer.core.instrument.MeterRegistry;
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

    private final InventoryServiceI inventoryService;
    private final MeterRegistry meterRegistry;

    @PostMapping("/reserve")
    public Result<Void> reserve(@RequestBody ReserveRequest request) {
        inventoryService.reserve(ReserveStockCmd.from(request));
        meterRegistry.counter("inventory.reserve", "result", "ok").increment();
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

    @PostMapping("/restock")
    public Result<Void> restock(@RequestBody OrderNoRequest request) {
        inventoryService.restock(request.orderNo());
        return Result.ok();
    }

    @GetMapping("/reconcile-diffs")
    public Result<List<ReconcileDiffDTO>> listReconcileDiffs() {
        return Result.ok(inventoryService.listReconcileDiffs());
    }

    @GetMapping("/{skuId}")
    public Result<StockDTO> getStock(@PathVariable Long skuId) {
        return Result.ok(inventoryService.getStock(skuId));
    }
}
