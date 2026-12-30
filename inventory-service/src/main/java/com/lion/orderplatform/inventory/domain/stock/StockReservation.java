package com.lion.orderplatform.inventory.domain.stock;

import com.lion.orderplatform.common.enums.ReservationStatus;

/**
 * 库存预扣记录：一条 (orderNo, skuId) 唯一，状态 RESERVED → CONFIRMED / RELEASED。
 */
public class StockReservation {

    private final Long id;
    private final String orderNo;
    private final Long skuId;
    private final int qty;
    private final ReservationStatus status;
    /** 命中的桶号（分桶模式）；单行模式为 null */
    private final Integer bucketNo;

    public StockReservation(Long id, String orderNo, Long skuId, int qty, ReservationStatus status) {
        this(id, orderNo, skuId, qty, status, null);
    }

    public StockReservation(Long id, String orderNo, Long skuId, int qty, ReservationStatus status, Integer bucketNo) {
        this.id = id;
        this.orderNo = orderNo;
        this.skuId = skuId;
        this.qty = qty;
        this.status = status;
        this.bucketNo = bucketNo;
    }

    /** 新建一条 RESERVED 预扣记录（单行模式，无桶号）。 */
    public static StockReservation reserved(Long id, String orderNo, Long skuId, int qty) {
        return new StockReservation(id, orderNo, skuId, qty, ReservationStatus.RESERVED, null);
    }

    /** 新建一条 RESERVED 预扣记录（分桶模式，记录命中的桶号）。 */
    public static StockReservation reserved(Long id, String orderNo, Long skuId, int qty, Integer bucketNo) {
        return new StockReservation(id, orderNo, skuId, qty, ReservationStatus.RESERVED, bucketNo);
    }

    /** 仍处于 RESERVED（可确认 / 可释放）。 */
    public boolean isReserved() {
        return status == ReservationStatus.RESERVED;
    }

    /** 已占用（RESERVED 或 CONFIRMED）——同一订单重复预扣时视为幂等命中。 */
    public boolean isActive() {
        return status == ReservationStatus.RESERVED || status == ReservationStatus.CONFIRMED;
    }

    public Long id() {
        return id;
    }

    public String orderNo() {
        return orderNo;
    }

    public Long skuId() {
        return skuId;
    }

    public int qty() {
        return qty;
    }

    public ReservationStatus status() {
        return status;
    }

    public Integer bucketNo() {
        return bucketNo;
    }
}
