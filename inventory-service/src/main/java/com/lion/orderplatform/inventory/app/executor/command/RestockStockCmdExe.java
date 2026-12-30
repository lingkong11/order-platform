package com.lion.orderplatform.inventory.app.executor.command;

import com.lion.orderplatform.common.BizException;
import com.lion.orderplatform.common.ErrorCode;
import com.lion.orderplatform.common.enums.ReservationStatus;
import com.lion.orderplatform.inventory.domain.gateway.StockBucketGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockCacheGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockGateway;
import com.lion.orderplatform.inventory.domain.gateway.StockReservationGateway;
import com.lion.orderplatform.inventory.domain.stock.StockReservation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 全额退款回补：仅 CONFIRMED 的预扣记录 CAS 为 RELEASED 并回补 DB 与 Redis 库存；幂等。 */
@Component
@RequiredArgsConstructor
public class RestockStockCmdExe {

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
            if (reservation.status() != ReservationStatus.CONFIRMED) {
                continue; // 未确认（RESERVED）或已释放（RELEASED）-> 不回补
            }
            if (reservationGateway.restockIfConfirmed(reservation.id())) {
                if (reservation.bucketNo() != null) {
                    stockBucketGateway.restore(reservation.skuId(), reservation.bucketNo(), reservation.qty());
                } else {
                    stockGateway.restore(reservation.skuId(), reservation.qty());
                }
                stockCacheGateway.refund(reservation.skuId(), reservation.qty());
            }
        }
    }
}
