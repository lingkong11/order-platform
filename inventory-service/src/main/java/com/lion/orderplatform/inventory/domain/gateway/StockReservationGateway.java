package com.lion.orderplatform.inventory.domain.gateway;

import com.lion.orderplatform.inventory.domain.stock.StockReservation;

import java.util.List;

/**
 * 库存预扣记录仓储。
 */
public interface StockReservationGateway {

    /** 查某订单对某 SKU 的预扣记录；不存在返回 null。 */
    StockReservation find(String orderNo, Long skuId);

    /** 查某订单的全部预扣记录。 */
    List<StockReservation> findByOrderNo(String orderNo);

    /** 新增预扣记录；并发插入由 uk(order_no, sku_id) 裁决（抛 DuplicateKeyException）。 */
    void save(StockReservation reservation);

    /** CAS：把该订单 RESERVED 的记录改为 CONFIRMED，返回影响行数。 */
    int confirmReserved(String orderNo);

    /** 该订单的预扣记录总数。 */
    long countByOrderNo(String orderNo);

    /** CAS：仅当记录仍为 RESERVED 时改为 RELEASED；返回是否抢到这次迁移。 */
    boolean releaseIfReserved(Long reservationId);

    /** CAS：仅当记录为 CONFIRMED 时改为 RELEASED（全额退款回补）；返回是否抢到这次迁移。 */
    boolean restockIfConfirmed(Long reservationId);
}
