package com.lion.orderplatform.inventory.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_stock")
public class StockEntity {

    @TableId(type = IdType.INPUT)
    private Long skuId;

    private String skuName;
    private Integer totalStock;
    private Integer availableStock;
    private Integer version;
    private LocalDateTime updatedAt;
}
