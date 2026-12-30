package com.lion.orderplatform.inventory.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.common.dto.ReserveRequest;
import com.lion.orderplatform.common.dto.StockResponse;
import com.lion.orderplatform.common.enums.ReservationStatus;
import com.lion.orderplatform.inventory.entity.StockEntity;
import com.lion.orderplatform.inventory.entity.StockReservationEntity;
import com.lion.orderplatform.inventory.mapper.StockMapper;
import com.lion.orderplatform.inventory.mapper.StockReservationMapper;
import com.lion.orderplatform.inventory.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class InventoryServiceImpl implements InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryServiceImpl.class);
    private static final String STOCK_KEY_PREFIX = "stock:";

    private static final DefaultRedisScript<Long> DEDUCT_SCRIPT =
            new DefaultRedisScript<>(loadScript("lua/stock_deduct.lua"), Long.class);
    private static final DefaultRedisScript<Long> REFUND_SCRIPT =
            new DefaultRedisScript<>(loadScript("lua/stock_refund.lua"), Long.class);

    private final StockMapper stockMapper;
    private final StockReservationMapper reservationMapper;
    private final StringRedisTemplate stringRedisTemplate;

    // ------------------------------------------------------------- reserve

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reserve(ReserveRequest request) {
        validate(request);

        List<ReserveRequest.ReserveItem> reservedInThisCall = new ArrayList<>();
        try {
            for (ReserveRequest.ReserveItem item : request.items()) {
                if (reserveOne(request.orderNo(), item)) {
                    reservedInThisCall.add(item);
                }
            }
        } catch (RuntimeException e) {
            // 事务会回滚 DB 变更，但 Redis 扣减需要补偿（幂等：仅在 key 存在时回补）
            for (ReserveRequest.ReserveItem item : reservedInThisCall) {
                try {
                    refundRedis(item.skuId(), item.qty());
                } catch (Exception ex) {
                    log.warn("Redis compensation failed for order {} sku {}: {}",
                            request.orderNo(), item.skuId(), ex.getMessage());
                }
            }
            throw e;
        }
    }

    /**
     * 预扣单个 SKU。
     *
     * @return true 表示本次新预扣；false 表示该订单已预扣过（幂等，无需处理）
     */
    private boolean reserveOne(String orderNo, ReserveRequest.ReserveItem item) {
        Long skuId = item.skuId();
        int qty = item.qty();

        StockReservationEntity existing = reservationMapper.selectOne(
                new LambdaQueryWrapper<StockReservationEntity>()
                        .eq(StockReservationEntity::getOrderNo, orderNo)
                        .eq(StockReservationEntity::getSkuId, skuId)
                        .last("LIMIT 1"));
        if (existing != null) {
            if (ReservationStatus.RESERVED.name().equals(existing.getStatus())
                    || ReservationStatus.CONFIRMED.name().equals(existing.getStatus())) {
                return false; // 幂等：已预扣 / 已确认
            }
            throw new BizException(ErrorCode.B_RESERVATION_RELEASED);
        }

        StockEntity stock = stockMapper.selectById(skuId);
        if (stock == null) {
            throw new BizException(ErrorCode.B_STOCK_NOT_FOUND);
        }

        boolean redisDeducted = false;
        Long luaResult = stringRedisTemplate.execute(
                DEDUCT_SCRIPT, List.of(stockKey(skuId)), String.valueOf(qty));
        if (luaResult != null && luaResult == 0L) {
            throw new BizException(ErrorCode.B_STOCK_INSUFFICIENT);
        }
        if (luaResult != null && luaResult == 1L) {
            redisDeducted = true;
        }
        // luaResult == -1（key 不存在）或 null：降级为纯 DB 条件更新（DB 是最终事实来源）

        int updated = stockMapper.update(null, new LambdaUpdateWrapper<StockEntity>()
                .eq(StockEntity::getSkuId, skuId)
                .ge(StockEntity::getAvailableStock, qty)
                .setSql("available_stock = available_stock - " + qty)
                .set(StockEntity::getUpdatedAt, LocalDateTime.now()));
        if (updated != 1) {
            if (redisDeducted) {
                refundRedis(skuId, qty);
            }
            throw new BizException(ErrorCode.B_STOCK_INSUFFICIENT);
        }

        StockReservationEntity reservation = new StockReservationEntity();
        reservation.setId(SnowflakeIdGenerator.id());
        reservation.setOrderNo(orderNo);
        reservation.setSkuId(skuId);
        reservation.setQty(qty);
        reservation.setStatus(ReservationStatus.RESERVED.name());
        LocalDateTime now = LocalDateTime.now();
        reservation.setCreatedAt(now);
        reservation.setUpdatedAt(now);
        try {
            reservationMapper.insert(reservation);
        } catch (DuplicateKeyException e) {
            if (redisDeducted) {
                refundRedis(skuId, qty);
            }
            throw new BizException(ErrorCode.B_IDEMPOTENT_CONFLICT);
        }
        return true;
    }

    // ------------------------------------------------------------- confirm

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void confirm(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo is required");
        }
        int updated = reservationMapper.update(null, new LambdaUpdateWrapper<StockReservationEntity>()
                .eq(StockReservationEntity::getOrderNo, orderNo)
                .eq(StockReservationEntity::getStatus, ReservationStatus.RESERVED.name())
                .set(StockReservationEntity::getStatus, ReservationStatus.CONFIRMED.name())
                .set(StockReservationEntity::getUpdatedAt, LocalDateTime.now()));

        if (updated == 0) {
            Long total = reservationMapper.selectCount(new LambdaQueryWrapper<StockReservationEntity>()
                    .eq(StockReservationEntity::getOrderNo, orderNo));
            if (total == null || total == 0) {
                throw new BizException(ErrorCode.B_RESERVATION_NOT_FOUND);
            }
            // 已经 CONFIRMED（或 RELEASED）-> 幂等返回
        }
    }

    // ------------------------------------------------------------- release

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void release(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo is required");
        }
        List<StockReservationEntity> reservations = reservationMapper.selectList(
                new LambdaQueryWrapper<StockReservationEntity>()
                        .eq(StockReservationEntity::getOrderNo, orderNo));
        if (reservations.isEmpty()) {
            throw new BizException(ErrorCode.B_RESERVATION_NOT_FOUND);
        }

        for (StockReservationEntity reservation : reservations) {
            if (!ReservationStatus.RESERVED.name().equals(reservation.getStatus())) {
                continue; // 已确认 / 已释放 -> 跳过（幂等）
            }
            int updated = reservationMapper.update(null, new LambdaUpdateWrapper<StockReservationEntity>()
                    .eq(StockReservationEntity::getId, reservation.getId())
                    .eq(StockReservationEntity::getStatus, ReservationStatus.RESERVED.name())
                    .set(StockReservationEntity::getStatus, ReservationStatus.RELEASED.name())
                    .set(StockReservationEntity::getUpdatedAt, LocalDateTime.now()));
            if (updated == 1) {
                stockMapper.update(null, new LambdaUpdateWrapper<StockEntity>()
                        .eq(StockEntity::getSkuId, reservation.getSkuId())
                        .setSql("available_stock = available_stock + " + reservation.getQty())
                        .set(StockEntity::getUpdatedAt, LocalDateTime.now()));
                refundRedis(reservation.getSkuId(), reservation.getQty());
            }
        }
    }

    // --------------------------------------------------------------- query

    @Override
    public StockResponse getStock(Long skuId) {
        StockEntity stock = stockMapper.selectById(skuId);
        if (stock == null) {
            throw new BizException(ErrorCode.B_STOCK_NOT_FOUND);
        }
        return new StockResponse(stock.getSkuId(), stock.getSkuName(), stock.getTotalStock(), stock.getAvailableStock());
    }

    // ------------------------------------------------------------- helpers

    private void refundRedis(Long skuId, int qty) {
        try {
            stringRedisTemplate.execute(REFUND_SCRIPT, List.of(stockKey(skuId)), String.valueOf(qty));
        } catch (Exception e) {
            log.warn("Redis refund failed for sku {} qty {}: {}", skuId, qty, e.getMessage());
        }
    }

    private static String stockKey(Long skuId) {
        return STOCK_KEY_PREFIX + skuId;
    }

    private void validate(ReserveRequest request) {
        if (request == null || request.orderNo() == null || request.orderNo().isBlank()
                || request.items() == null || request.items().isEmpty()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo and items are required");
        }
        for (ReserveRequest.ReserveItem item : request.items()) {
            if (item == null || item.skuId() == null || item.qty() == null || item.qty() <= 0) {
                throw new BizException(ErrorCode.B_BAD_REQUEST, "invalid reserve item");
            }
        }
    }

    private static String loadScript(String path) {
        try (InputStream in = InventoryServiceImpl.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Lua script not found: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load lua script: " + path, e);
        }
    }
}
