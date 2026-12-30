package com.lion.orderplatform.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 幂等记录表：主键即 Idempotency-Key，resultRef 指向已创建的订单号。 */
@Data
@TableName("t_idempotent")
public class IdempotentEntity {

    @TableId(type = IdType.INPUT)
    private String idemKey;

    private String bizType;
    private String resultRef;
    private LocalDateTime createdAt;
}
