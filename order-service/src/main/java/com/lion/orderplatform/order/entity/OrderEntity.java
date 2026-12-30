package com.lion.orderplatform.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_order")
public class OrderEntity {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String orderNo;
    private Long userId;
    /** 金额单位：分 */
    private Long totalAmount;
    /** {@link com.lion.orderplatform.common.enums.OrderStatus} */
    private String status;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
