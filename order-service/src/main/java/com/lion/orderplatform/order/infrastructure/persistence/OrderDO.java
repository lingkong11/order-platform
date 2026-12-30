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
    /** 应付金额（分）= 原价 - 优惠 */
    private Long totalAmount;
    /** 原价总额（分，优惠前） */
    private Long originalAmount;
    /** 总优惠金额（分） */
    private Long discountAmount;
    /** 使用的用户券 ID */
    private Long userCouponId;
    /** 订单状态名，见 {@link com.lion.orderplatform.common.enums.OrderStatus} */
    private String status;
    /** 已退款金额（分） */
    private Long refundedAmount;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
