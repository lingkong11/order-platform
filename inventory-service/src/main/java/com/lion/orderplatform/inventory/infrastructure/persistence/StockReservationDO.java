package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_stock_reservation 数据对象。 */
@Data
@TableName("t_stock_reservation")
public class StockReservationDO {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String orderNo;
    private Long skuId;
    private Integer qty;
    /** RESERVED / CONFIRMED / RELEASED */
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
