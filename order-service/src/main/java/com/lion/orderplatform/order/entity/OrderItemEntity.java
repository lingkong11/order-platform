package com.lion.orderplatform.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("t_order_item")
public class OrderItemEntity {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String orderNo;
    private Long skuId;
    private String skuName;
    /** 单价（分） */
    private Long price;
    private Integer qty;
}
