package com.lion.orderplatform.payment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_payment")
public class PaymentEntity {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String payNo;
    private String orderNo;
    /** 金额单位：分 */
    private Long amount;
    /** {@link com.lion.orderplatform.common.enums.PaymentStatus} */
    private String status;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
