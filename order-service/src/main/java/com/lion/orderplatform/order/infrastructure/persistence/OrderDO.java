package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_order 数据对象（仅用于持久化，与领域模型 {@code Order} 分离）。 */
@Data
@TableName("t_order")
public class OrderDO {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String orderNo;
    private Long userId;
    /** 金额单位：分 */
    private Long totalAmount;
    /** 订单状态名，见 {@link com.lion.orderplatform.common.enums.OrderStatus} */
    private String status;
    /** 已退款金额（分） */
    private Long refundedAmount;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
