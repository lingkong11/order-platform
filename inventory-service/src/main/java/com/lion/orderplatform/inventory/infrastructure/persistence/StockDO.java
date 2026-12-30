package com.lion.orderplatform.inventory.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_stock 数据对象。 */
@Data
@TableName("t_stock")
public class StockDO {

    @TableId(type = IdType.INPUT)
    private Long skuId;

    private String skuName;
    private Integer totalStock;
    private Integer availableStock;
    private Integer version;
    private LocalDateTime updatedAt;
}
