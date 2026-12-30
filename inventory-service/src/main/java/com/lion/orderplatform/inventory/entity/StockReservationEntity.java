package com.lion.orderplatform.inventory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 库存预扣流水：一条 (orderNo, skuId) 唯一，状态 RESERVED -> CONFIRMED / RELEASED。 */
@Data
@TableName("t_stock_reservation")
public class StockReservationEntity {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String orderNo;
    private Long skuId;
    private Integer qty;
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
