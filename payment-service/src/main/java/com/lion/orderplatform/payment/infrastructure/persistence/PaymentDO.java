package com.lion.orderplatform.payment.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_payment 数据对象。 */
@Data
@TableName("t_payment")
public class PaymentDO {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String payNo;
    private String orderNo;
    /** 金额单位：分 */
    private Long amount;
    /** INIT / SUCCESS / FAILED，见 {@link com.lion.orderplatform.common.enums.PaymentStatus} */
    private String status;
    /** 已退款金额（分） */
    private Long refundedAmount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
