package com.lion.orderplatform.payment.infrastructure.persistence;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** t_refund 数据对象。 */
@Data
@TableName("t_refund")
public class RefundDO {

    @TableId(type = IdType.INPUT)
    private Long id;

    private String refundNo;
    private String payNo;
    private String orderNo;
    /** 金额单位：分 */
    private Long amount;
    /** INIT / SUCCESS / FAILED */
    private String status;
    private String idemKey;
    private String reason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
