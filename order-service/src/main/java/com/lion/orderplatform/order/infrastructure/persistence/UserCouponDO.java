package com.lion.orderplatform.order.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_user_coupon 数据对象（用户券：满 threshold 减 amount，一次性使用）。 */
@Data
@TableName("t_user_coupon")
public class UserCouponDO {

    @TableId(type = IdType.INPUT)
    private Long id;

    private Long couponId;
    private Long userId;
    /** 面额（分） */
    private Long amount;
    /** 使用门槛（分） */
    private Long threshold;
    /** UNUSED / USED */
    private String status;
    private String usedOrderNo;
    private LocalDateTime usedAt;
    private LocalDateTime expireAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
