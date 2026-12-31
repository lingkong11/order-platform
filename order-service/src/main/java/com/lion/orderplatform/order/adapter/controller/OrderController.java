package com.lion.orderplatform.order.adapter.controller;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.Result;
import com.lion.orderplatform.order.adapter.ratelimit.CreateOrderRateLimiter;
import com.lion.orderplatform.order.app.OrderServiceI;
import com.lion.orderplatform.order.app.dto.CreateOrderCmd;
import com.lion.orderplatform.order.app.dto.OrderCursorPage;
import com.lion.orderplatform.order.app.dto.OrderDTO;
import com.lion.orderplatform.order.app.dto.OrderStatusLogDTO;
import com.lion.orderplatform.order.app.dto.PricePreviewDTO;
import com.lion.orderplatform.order.app.dto.PricePreviewQry;
import io.micrometer.core.instrument.MeterRegistry;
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
import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderServiceI orderService;
    private final CreateOrderRateLimiter createOrderRateLimiter;
    private final MeterRegistry meterRegistry;

    /**
     * 创建订单。带 Idempotency-Key 时同一 key 只会创建一个订单：
     * 并发场景由 t_idempotent 主键唯一约束裁决，冲突后重查返回已存在的订单。
     */
    @PostMapping
    public Result<OrderDTO> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody CreateOrderCmd cmd) {
        if (!createOrderRateLimiter.tryAcquire()) {
            // 被限流也要打点：告警看 order.create{result=rate_limited} 的比例
            meterRegistry.counter("order.create", "result", "rate_limited").increment();
            throw new BizException(ErrorCode.B_RATE_LIMITED);
        }
        cmd.setIdempotencyKey(idempotencyKey);
        long startNanos = System.nanoTime();
        try {
            OrderDTO created = orderService.createOrder(cmd);
            recordCreate("created", startNanos);
            return Result.ok(created);
        } catch (DuplicateKeyException e) {
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                OrderDTO existing = orderService.findByIdempotentKey(idempotencyKey.trim());
                if (existing != null) {
                    recordCreate("idempotent_replay", startNanos);
                    return Result.ok(existing);
                }
            }
            throw new BizException(ErrorCode.B_IDEMPOTENT_CONFLICT);
        }
    }

    private void recordCreate(String result, long startNanos) {
        meterRegistry.counter("order.create", "result", result).increment();
        meterRegistry.timer("order.create.latency", "result", result)
                .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
    }

    /** 价格试算（与下单共用 PriceCalculator；不创建订单、不核销券）。 */
    @PostMapping("/price-preview")
    public Result<PricePreviewDTO> previewPrice(@RequestBody PricePreviewQry qry) {
        return Result.ok(orderService.previewPrice(qry));
    }

    @GetMapping("/{orderNo}")
    public Result<OrderDTO> get(@PathVariable String orderNo) {
        return Result.ok(orderService.getByOrderNo(orderNo));
    }

    @PostMapping("/{orderNo}/cancel")
    public Result<OrderDTO> cancel(@PathVariable String orderNo) {
        OrderDTO dto = orderService.cancel(orderNo);
        meterRegistry.counter("order.cancel").increment();
        return Result.ok(dto);
    }

    @GetMapping("/{orderNo}/status-logs")
    public Result<List<OrderStatusLogDTO>> listStatusLogs(@PathVariable String orderNo) {
        return Result.ok(orderService.listStatusLogs(orderNo));
    }

    /**
     * 用户订单游标分页（深分页推荐）：GET /api/orders/cursor?userId=&cursor=&size=
     * 响应 {items, nextCursor, hasMore}；cursor 为空表示首页。
     */
    @GetMapping("/cursor")
    public Result<OrderCursorPage> listByCursor(
            @RequestParam Long userId,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(orderService.listByUserCursor(userId, cursor, size));
    }

    @GetMapping
    public Result<List<OrderDTO>> list(
            @RequestParam Long userId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(orderService.listByUser(userId, page, size));
    }
}