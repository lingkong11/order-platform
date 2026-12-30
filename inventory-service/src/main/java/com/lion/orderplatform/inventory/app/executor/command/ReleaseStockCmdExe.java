package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.inventory.domain.gateway.StockBucketGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockReservationGateway;
import com.lion.orderplatform.inventory.domain.stock.StockReservation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 释放预扣（取消 / 超时）：RESERVED → RELEASED，回补 DB 与 Redis 库存，幂等。 */
@Component
@RequiredArgsConstructor
public class ReleaseStockCmdExe {

    private final StockGateway stockGateway;
    private final StockReservationGateway reservationGateway;
    private final StockCacheGateway stockCacheGateway;
    private final StockBucketGateway stockBucketGateway;

    @Transactional(rollbackFor = Exception.class)
    public void execute(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw new BizException(ErrorCode.B_BAD_REQUEST, "orderNo is required");
        }
        List<StockReservation> reservations = reservationGateway.findByOrderNo(orderNo);
        if (reservations.isEmpty()) {
            throw new BizException(ErrorCode.B_RESERVATION_NOT_FOUND);
        }

        for (StockReservation reservation : reservations) {
            if (!reservation.isReserved()) {
                continue; // 已确认 / 已释放 -> 跳过（幂等）
            }
            // CAS 抢到迁移才回补库存，避免并发重复释放
            if (reservationGateway.releaseIfReserved(reservation.id())) {
                restoreStock(reservation);
                stockCacheGateway.refund(reservation.skuId(), reservation.qty());
            }
        }
    }

    private void restoreStock(StockReservation reservation) {
        if (reservation.bucketNo() != null) {
            stockBucketGateway.restore(reservation.skuId(), reservation.bucketNo(), reservation.qty());
        } else {
            stockGateway.restore(reservation.skuId(), reservation.qty());
        }
    }
}
