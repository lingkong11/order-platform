package com.lion.orderplatform.order.controller;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.common.dto.CreateOrderRequest;
import com.lion.orderplatform.common.dto.OrderResponse;
import com.lion.orderplatform.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    /**
     * 创建订单。带 Idempotency-Key 时同一 key 只会创建一个订单：
     * 并发场景由 t_idempotent 主键唯一约束裁决，冲突后重查返回已存在的订单。
     */
    @PostMapping
    public Result<OrderResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody CreateOrderRequest request) {
        try {
            return Result.ok(orderService.createOrder(request, idempotencyKey));
        } catch (DuplicateKeyException e) {
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                OrderResponse existing = orderService.findByIdempotentKey(idempotencyKey.trim());
                if (existing != null) {
                    return Result.ok(existing);
                }
            }
            throw new BizException(ErrorCode.IDEMPOTENT_CONFLICT);
        }
    }

    @GetMapping("/{orderNo}")
    public Result<OrderResponse> get(@PathVariable String orderNo) {
        return Result.ok(orderService.getByOrderNo(orderNo));
    }

    @PostMapping("/{orderNo}/cancel")
    public Result<OrderResponse> cancel(@PathVariable String orderNo) {
        return Result.ok(orderService.cancel(orderNo));
    }

    @GetMapping
    public Result<List<OrderResponse>> list(
            @RequestParam Long userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(orderService.listByUser(userId, page, size));
    }
}
