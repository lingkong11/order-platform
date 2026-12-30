package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.lion.orderplatform.common.enums.ReservationStatus;
import com.lion.orderplatform.inventory.domain.gateway.StockReservationGateway;
import com.lion.orderplatform.inventory.domain.stock.StockReservation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * {@link StockReservationGateway} 实现：t_stock_reservation，uk(order_no, sku_id) 兜底重复预扣。
 */
@Repository
@RequiredArgsConstructor
public class StockReservationGatewayImpl implements StockReservationGateway {

    private final StockReservationMapper reservationMapper;

    @Override
    public StockReservation find(String orderNo, Long skuId) {
        StockReservationDO entity = reservationMapper.selectOne(new LambdaQueryWrapper<StockReservationDO>()
                .eq(StockReservationDO::getOrderNo, orderNo)
                .eq(StockReservationDO::getSkuId, skuId)
                .last("LIMIT 1"));
        return entity == null ? null : toDomain(entity);
    }

    @Override
    public List<StockReservation> findByOrderNo(String orderNo) {
        return reservationMapper.selectList(new LambdaQueryWrapper<StockReservationDO>()
                        .eq(StockReservationDO::getOrderNo, orderNo))
                .stream()
                .map(StockReservationGatewayImpl::toDomain)
                .toList();
    }

    @Override
    public void save(StockReservation reservation) {
        LocalDateTime now = LocalDateTime.now();
        StockReservationDO entity = new StockReservationDO();
        entity.setId(reservation.id());
        entity.setOrderNo(reservation.orderNo());
        entity.setSkuId(reservation.skuId());
        entity.setQty(reservation.qty());
        entity.setBucketNo(reservation.bucketNo());
        entity.setStatus(reservation.status().name());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        reservationMapper.insert(entity);
    }

    @Override
    public int confirmReserved(String orderNo) {
        return reservationMapper.update(null, new LambdaUpdateWrapper<StockReservationDO>()
                .eq(StockReservationDO::getOrderNo, orderNo)
                .eq(StockReservationDO::getStatus, ReservationStatus.RESERVED.name())
                .set(StockReservationDO::getStatus, ReservationStatus.CONFIRMED.name())
                .set(StockReservationDO::getUpdatedAt, LocalDateTime.now()));
    }

    @Override
    public long countByOrderNo(String orderNo) {
        Long total = reservationMapper.selectCount(new LambdaQueryWrapper<StockReservationDO>()
                .eq(StockReservationDO::getOrderNo, orderNo));
        return total == null ? 0L : total;
    }

    @Override
    public boolean releaseIfReserved(Long reservationId) {
        int updated = reservationMapper.update(null, new LambdaUpdateWrapper<StockReservationDO>()
                .eq(StockReservationDO::getId, reservationId)
                .eq(StockReservationDO::getStatus, ReservationStatus.RESERVED.name())
                .set(StockReservationDO::getStatus, ReservationStatus.RELEASED.name())
                .set(StockReservationDO::getUpdatedAt, LocalDateTime.now()));
        return updated == 1;
    }

    @Override
    public boolean restockIfConfirmed(Long reservationId) {
        int updated = reservationMapper.update(null, new LambdaUpdateWrapper<StockReservationDO>()
                .eq(StockReservationDO::getId, reservationId)
                .eq(StockReservationDO::getStatus, ReservationStatus.CONFIRMED.name())
                .set(StockReservationDO::getStatus, ReservationStatus.RELEASED.name())
                .set(StockReservationDO::getUpdatedAt, LocalDateTime.now()));
        return updated == 1;
    }

    private static StockReservation toDomain(StockReservationDO entity) {
        return new StockReservation(
                entity.getId(),
                entity.getOrderNo(),
                entity.getSkuId(),
                entity.getQty(),
                ReservationStatus.valueOf(entity.getStatus()),
                entity.getBucketNo());
    }
}
