package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.SnowflakeIdGenerator;
import com.lion.orderplatform.inventory.app.dto.ReserveStockCmd;
import com.lion.orderplatform.inventory.domain.gateway.StockBucketGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockReservationGateway;
import com.lion.orderplatform.inventory.domain.stock.Stock;
import com.lion.orderplatform.inventory.domain.stock.StockDeductOutcome;
import com.lion.orderplatform.inventory.domain.stock.StockReservation;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 预扣库存用例：同一 orderNo+skuId 幂等；Redis Lua 预扣 + DB 条件更新；失败补偿（回补 Redis / DB 事务回滚）。
 */
@Component
@RequiredArgsConstructor
public class ReserveStockCmdExe {

    private final StockGateway stockGateway;
    private final StockReservationGateway reservationGateway;
    private final StockCacheGateway stockCacheGateway;
    private final StockBucketGateway stockBucketGateway;

    @Transactional(rollbackFor = Exception.class)
    public void execute(ReserveStockCmd cmd) {
        validate(cmd);

        List<ReserveStockCmd.ReserveItem> reservedInThisCall = new ArrayList<>();
        try {
            for (ReserveStockCmd.ReserveItem item : cmd.items()) {
                if (reserveOne(cmd.orderNo(), item)) {
                    reservedInThisCall.add(item);
                }
            }
        } catch (RuntimeException e) {
            // 事务会回滚 DB 变更，但 Redis 扣减需要补偿（回补失败只记日志，不遮盖原始异常）
            for (ReserveStockCmd.ReserveItem item : reservedInThisCall) {
                stockCacheGateway.refund(item.skuId(), item.qty());
            }
            throw e;
        }
    }

    /**
     * 预扣单个 SKU。
     *
     * @return true 表示本次新预扣；false 表示该订单已预扣过（幂等，无需处理）
     */
    private boolean reserveOne(String orderNo, ReserveStockCmd.ReserveItem item) {
        Long skuId = item.skuId();
        int qty = item.qty();

        StockReservation existing = reservationGateway.find(orderNo, skuId);
        if (existing != null) {
            if (existing.isActive()) {
                return false; // 幂等：已预扣 / 已确认
            }
            throw new BizException(ErrorCode.B_RESERVATION_RELEASED);
        }

        Stock stock = stockGateway.findById(skuId);
        if (stock == null) {
            throw new BizException(ErrorCode.B_STOCK_NOT_FOUND);
        }
        if (!stock.hasEnough(qty)) {
            throw new BizException(ErrorCode.B_STOCK_INSUFFICIENT);
        }

        StockDeductOutcome outcome = stockCacheGateway.tryDeduct(skuId, qty);
        if (outcome == StockDeductOutcome.INSUFFICIENT) {
            throw new BizException(ErrorCode.B_STOCK_INSUFFICIENT);
        }
        boolean redisDeducted = outcome == StockDeductOutcome.DEDUCTED;
        // NO_KEY：降级为纯 DB 条件更新（DB 是最终事实来源）

        // 分桶模式：按订单号哈希选起始桶并顺序探测；单行模式：直接条件更新 t_stock
        Integer bucketNo = stock.bucketed() ? deductFromBuckets(orderNo, skuId, qty, stock.bucketCount()) : null;
        boolean deducted = stock.bucketed() ? bucketNo != null : stockGateway.deduct(skuId, qty);
        if (!deducted) {
            if (redisDeducted) {
                stockCacheGateway.refund(skuId, qty);
            }
            throw new BizException(ErrorCode.B_STOCK_INSUFFICIENT);
        }

        try {
            reservationGateway.save(StockReservation.reserved(SnowflakeIdGenerator.id(), orderNo, skuId, qty, bucketNo));
        } catch (DuplicateKeyException e) {
            if (redisDeducted) {
                stockCacheGateway.refund(skuId, qty);
            }
            throw new BizException(ErrorCode.B_IDEMPOTENT_CONFLICT);
        }
        return true;
    }

    /** 从起始桶开始顺序探测，返回命中的桶号；全部不足返回 null。 */
    private Integer deductFromBuckets(String orderNo, Long skuId, int qty, int bucketCount) {
        int start = Math.floorMod((orderNo + ":" + skuId).hashCode(), bucketCount);
        for (int i = 0; i < bucketCount; i++) {
            int bucketNo = (start + i) % bucketCount;
            if (stockBucketGateway.deduct(skuId, bucketNo, qty)) {
                return bucketNo;
            }
        }
        return null;
    }

    private void validate(ReserveStockCmd cmd) {
        if (cmd == null || cmd.orderNo() == null || cmd.orderNo().isBlank()
                || cmd.items() == null || cmd.items().isEmpty()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo and items are required");
        }
        for (ReserveStockCmd.ReserveItem item : cmd.items()) {
            if (item == null || item.skuId() == null || item.qty() == null || item.qty() <= 0) {
                throw new BizException(ErrorCode.B_BAD_REQUEST, "invalid reserve item");
            }
        }
    }
}
