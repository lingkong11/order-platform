package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** t_order_item 数据对象。 */
@Data
@TableName("t_order_item")
public class OrderItemDO {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String orderNo;
    private Long skuId;
    private String skuName;
    /** 单价（分） */
    private Long price;
    private Integer qty;
    /** 分摊到本行的优惠金额（分） */
    private Long discountAmount;
}
